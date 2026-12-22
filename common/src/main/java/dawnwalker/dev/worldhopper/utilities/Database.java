package dawnwalker.dev.worldhopper.utilities;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * All PostgreSQL access for one Paper server.
 * <p>
 * Deliberately has no Bukkit/Paper dependency (it only needs an SLF4J logger) so it can be tested against a real
 * database without a running server. Paper's {@code JavaPlugin#getSLF4JLogger()} provides the logger.
 * <p>
 * Ownership model:
 * <ul>
 *     <li>Every server registers a row in {@code server_session} and must {@link #heartbeat()} it every
 *     {@link #HEARTBEAT_SECONDS} seconds.</li>
 *     <li>A server may only claim a player whose owner is NULL, itself, or a session whose heartbeat is older
 *     than {@link #STALE_SECONDS} (a crashed server).</li>
 *     <li>Every claim increments {@code owner_epoch}; every save is fenced on (session, epoch) so a server that lost
 *     ownership cannot overwrite newer data. A fenced-out save is reported as {@link SaveResult#REJECTED}.</li>
 * </ul>
 */
public class Database {

    /** How often servers refresh {@code server_session.last_seen}. */
    public static final int HEARTBEAT_SECONDS = 5;
    /** A session whose heartbeat is older than this is considered dead and its players may be claimed. */
    public static final int STALE_SECONDS = 15;

    private final Logger logger;

    private String url;
    private String username;
    private String password;

    private HikariDataSource dataSource;

    /**
     * Dedicated pool for async database work. Unlike the JVM common pool it can be drained on shutdown, so
     * {@link #close()} waits for in-flight saves instead of letting the JVM kill them.
     */
    private final ExecutorService executor;

    private String serverName;
    private volatile UUID serverSession;

    public Database(Logger logger) {
        this.logger = logger;
        AtomicInteger n = new AtomicInteger();
        this.executor = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "WorldHopper-DB-" + n.incrementAndGet());
            t.setDaemon(true); // close() drains it explicitly; daemon only matters if close() is never called
            return t;
        });
    }

    public String getUrl() {
        return this.url;
    }

    public String getServerName() {
        return this.serverName;
    }

    public UUID getServerSession() {
        return this.serverSession;
    }

    public DataSource getDataSource() {
        return dataSource;
    }

    /**
     * Reads connection settings from {@code database.properties} on the classpath.
     *
     * @return true if all three properties were found.
     */
    public boolean init(String serverName) {
        this.serverName = serverName;

        Properties properties = new Properties();
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("database.properties")) {
            if (input == null) {
                logger.error("Unable to locate database.properties");
                return false;
            }
            properties.load(input);
        } catch (IOException e) {
            logger.error("Unable to read database.properties", e);
            return false;
        }

        configure(serverName,
                properties.getProperty("database.url"),
                properties.getProperty("database.username"),
                properties.getProperty("database.password"));
        return url != null && username != null && password != null;
    }

    /** Sets connection settings directly (used by tests and by {@link #init(String)}). */
    public void configure(String serverName, String url, String username, String password) {
        this.serverName = serverName;
        this.url = url != null ? url.trim() : null;
        this.username = username != null ? username.trim() : null;
        this.password = password;
    }

    /** @return true if the pool was created and a connection could be opened. */
    public boolean connectToDatabase() {
        if (this.url == null || this.username == null || this.password == null) {
            logger.error("Some database properties are null!");
            return false;
        }

        try {
            HikariConfig config = new HikariConfig();
            config.setJdbcUrl(this.url);
            config.setUsername(this.username);
            config.setPassword(this.password);
            config.setPoolName("WorldHopper-" + serverName);
            config.setMaximumPoolSize(10);
            config.setConnectionTimeout(5_000);
            // Paper's plugin.yml 'libraries:' loader hides the driver from DriverManager; name it explicitly.
            config.setDriverClassName("org.postgresql.Driver");

            this.dataSource = new HikariDataSource(config); // fails fast if the database is unreachable
            return true;
        } catch (Exception e) {
            logger.error("Error occurred when connecting to database!", e);
            this.dataSource = null;
            return false;
        }
    }

    private boolean initializeSchema() {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("schema.sql")) {
            if (is == null) {
                logger.error("schema.sql not found on the classpath");
                return false;
            }

            String sql = new String(is.readAllBytes(), StandardCharsets.UTF_8);

            try (Connection conn = this.dataSource.getConnection();
                 Statement stmt = conn.createStatement()) {
                // schema.sql wraps itself in BEGIN/COMMIT with an advisory lock, so run it statement by statement
                for (String query : sql.split(";")) {
                    String trimmed = query.trim();
                    if (!trimmed.isEmpty()) {
                        stmt.execute(trimmed);
                    }
                }
            }
            return true;
        } catch (IOException | SQLException e) {
            logger.error("Error occurred while initializing schema!", e);
            return false;
        }
    }

    /**
     * Creates the schema if needed, registers this server's session and removes older sessions with the same
     * server name. Removing a session releases every player it owned (FK {@code ON DELETE SET NULL}).
     *
     * @return true on success. On false the server must not accept players.
     */
    public boolean beginSession() {
        if (dataSource == null || !initializeSchema()) {
            return false;
        }

        final String REGISTER = "INSERT INTO server_session (session_id, server_name) VALUES (?, ?)";
        // Clear old server sessions with same name but different session ids (previous run / crash)
        final String CLEAR_SESSIONS = "DELETE FROM server_session WHERE server_name = ? AND session_id <> ?";

        UUID session = UUID.randomUUID();

        try (Connection c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            try (PreparedStatement register = c.prepareStatement(REGISTER);
                 PreparedStatement clearSessions = c.prepareStatement(CLEAR_SESSIONS)) {

                register.setObject(1, session);
                register.setString(2, serverName);
                register.executeUpdate();

                clearSessions.setString(1, serverName);
                clearSessions.setObject(2, session);
                int removed = clearSessions.executeUpdate();

                c.commit();
                this.serverSession = session;
                logger.info("Registered server session {} (removed {} stale session(s))", session, removed);
                return true;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        } catch (SQLException | RuntimeException e) {
            logger.error("Error occurred while registering server session.", e);
            return false;
        }
    }

    /**
     * Refreshes this server's {@code last_seen}. Call every {@link #HEARTBEAT_SECONDS} seconds from an async task.
     *
     * @return true if the session row was updated. False means the database is unreachable or the row was deleted
     * (e.g. another server with the same name started), in which case this server no longer owns anyone.
     */
    public boolean heartbeat() {
        if (dataSource == null || serverSession == null) return false;
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE server_session SET last_seen = now() WHERE session_id = ?")) {
            ps.setObject(1, serverSession);
            if (ps.executeUpdate() == 1) return true;
            logger.error("Heartbeat found no session row for {}: this server's leases are gone!", serverSession);
            return false;
        } catch (SQLException | RuntimeException e) {
            logger.error("Heartbeat failed", e);
            return false;
        }
    }

    /**
     * Deletes this server's session row. {@code ON DELETE SET NULL} releases every player it still owned.
     * Call on clean shutdown after all players were saved.
     */
    public boolean endSession() {
        if (dataSource == null || serverSession == null) return false;
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("DELETE FROM server_session WHERE session_id = ?")) {
            ps.setObject(1, serverSession);
            ps.executeUpdate();
            logger.info("Ended server session {}", serverSession);
            serverSession = null;
            return true;
        } catch (SQLException | RuntimeException e) {
            logger.error("Error occurred while ending server session.", e);
            return false;
        }
    }

    /**
     * Claims ownership of a player and returns their stored state, creating the row for a new player.
     * Blocking: call from an async thread (e.g. AsyncPlayerPreLoginEvent).
     *
     * @return the state with the new epoch, or null if another live server owns the player (retry later) or the
     * database failed.
     */
    public PlayerState claimPlayerState(UUID playerID) {
        if (dataSource == null || serverSession == null) {
            logger.error("Cannot claim {}: no database session", playerID);
            return null;
        }

        final String CLAIM = """
            INSERT INTO player_state AS p (player_uuid, owner_session, server_name)
            VALUES (?, ?, ?)
            ON CONFLICT (player_uuid)
            DO UPDATE
            SET         owner_session = EXCLUDED.owner_session,
                        owner_epoch   = p.owner_epoch + 1,
                        server_name   = EXCLUDED.server_name
            WHERE       p.owner_session IS NULL
                     OR p.owner_session = EXCLUDED.owner_session
                     OR NOT EXISTS (SELECT 1 FROM server_session s
                                    WHERE s.session_id = p.owner_session
                                      AND s.last_seen > now() - make_interval(secs => ?))
            RETURNING inventory, held_slot, xp_level, xp_progress, owner_epoch
            """;

        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(CLAIM)) {

            ps.setObject(1, playerID);
            ps.setObject(2, this.serverSession);
            ps.setString(3, this.serverName);
            ps.setInt(4, STALE_SECONDS);
            ps.setQueryTimeout(5); // seconds before the server cancels the statement

            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null; // 0 rows = a live server still owns the player
                return new PlayerState(
                        playerID,
                        rs.getBytes("inventory"),
                        rs.getInt("held_slot"),
                        rs.getInt("xp_level"),
                        rs.getFloat("xp_progress"),
                        rs.getLong("owner_epoch")
                );
            }
        } catch (SQLException | RuntimeException e) {
            logger.error("Error occurred while claiming player {}.", playerID, e);
            return null;
        }
    }

    public CompletableFuture<PlayerState> claimPlayerStateAsync(UUID playerID) {
        return CompletableFuture.supplyAsync(() -> claimPlayerState(playerID), executor);
    }

    /**
     * Saves a player's state, fenced on this server's session and the state's epoch, and optionally releases
     * ownership. A history row is written only if the save was applied.
     */
    public SaveResult saveAndMaybeRelease(PlayerState state, boolean release, String reason) {
        if (dataSource == null || serverSession == null) {
            logger.error("Cannot save {} ({}): no database session", state.getUuid(), reason);
            return SaveResult.ERROR;
        }

        final String SAVE = """
                UPDATE player_state
                SET    inventory = ?, held_slot = ?, xp_level = ?, xp_progress = ?,
                       owner_session = CASE WHEN ? THEN NULL ELSE owner_session END,
                       updated_at = now()
                WHERE  player_uuid = ? AND owner_session = ? AND owner_epoch = ?
                """;

        final String HISTORY = """
                INSERT INTO player_state_history
                    (player_uuid, inventory, held_slot, xp_level, xp_progress, reason, server_name)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """;

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement save = conn.prepareStatement(SAVE);
                 PreparedStatement history = conn.prepareStatement(HISTORY)) {

                save.setBytes(1, state.getInventoryBytes());
                save.setInt(2, state.getHeldSlot());
                save.setInt(3, state.getLevel());
                save.setFloat(4, state.getProgress());
                save.setBoolean(5, release);
                save.setObject(6, state.getUuid());
                save.setObject(7, serverSession);
                save.setLong(8, state.getEpoch());

                if (save.executeUpdate() != 1) {
                    // Fenced out: another server claimed this player (newer epoch) or it was already released.
                    conn.rollback();
                    logger.warn("Save REJECTED for {} ({}, epoch {}): this server no longer owns the player",
                            state.getUuid(), reason, state.getEpoch());
                    return SaveResult.REJECTED;
                }

                history.setObject(1, state.getUuid());
                history.setBytes(2, state.getInventoryBytes());
                history.setInt(3, state.getHeldSlot());
                history.setInt(4, state.getLevel());
                history.setFloat(5, state.getProgress());
                history.setString(6, reason);
                history.setString(7, serverName);
                history.executeUpdate();

                conn.commit();
                return SaveResult.SAVED;

            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                logger.error("Error occurred while saving player {} ({}).", state.getUuid(), reason, e);
                return SaveResult.ERROR;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException | RuntimeException e) {
            logger.error("Error occurred while saving player {} ({}).", state.getUuid(), reason, e);
            return SaveResult.ERROR;
        }
    }

    public CompletableFuture<SaveResult> saveAndMaybeReleaseAsync(PlayerState state, boolean release, String reason) {
        return CompletableFuture.supplyAsync(() -> saveAndMaybeRelease(state, release, reason), executor);
    }

    /**
     * Releases a player this server claimed but never used (e.g. the login was refused after pre-login).
     * Fenced on the epoch so it cannot release a newer claim.
     */
    public boolean releaseIfOwned(UUID playerID, long epoch) {
        if (dataSource == null || serverSession == null) return false;
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("""
                     UPDATE player_state SET owner_session = NULL
                     WHERE player_uuid = ? AND owner_session = ? AND owner_epoch = ?
                     """)) {
            ps.setObject(1, playerID);
            ps.setObject(2, serverSession);
            ps.setLong(3, epoch);
            return ps.executeUpdate() == 1;
        } catch (SQLException | RuntimeException e) {
            logger.error("Error occurred while releasing player {}.", playerID, e);
            return false;
        }
    }

    public CompletableFuture<Boolean> releaseIfOwnedAsync(UUID playerID, long epoch) {
        return CompletableFuture.supplyAsync(() -> releaseIfOwned(playerID, epoch), executor);
    }

    public String getPlayerServerName(UUID playerID) {
        if (dataSource == null) return null;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement serverQuery = conn.prepareStatement(
                     "SELECT server_name FROM player_state WHERE player_uuid = ?")) {
            serverQuery.setObject(1, playerID);
            try (ResultSet result = serverQuery.executeQuery()) {
                return result.next() ? result.getString("server_name") : null;
            }
        } catch (SQLException | RuntimeException e) {
            logger.error("Error occurred while retrieving player server name.", e);
            return null;
        }
    }

    /**
     * Waits (up to the timeout) for queued async work, then closes the pool. Call last in onDisable.
     */
    public void close(long timeout, TimeUnit unit) {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(timeout, unit)) {
                logger.warn("Database executor did not finish within {} {}", timeout, unit);
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
        }
        if (dataSource != null) {
            dataSource.close();
        }
    }
}
