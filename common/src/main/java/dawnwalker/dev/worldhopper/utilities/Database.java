package dawnwalker.dev.worldhopper.utilities;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import net.kyori.adventure.text.Component;
import org.bukkit.plugin.java.JavaPlugin;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public class Database {

    private final JavaPlugin plugin;

    private String url;
    private String username;
    private String password;

    private HikariDataSource dataSource;

    private String serverName;
    private UUID serverSession;

    public Database(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public String getUrl() {
        return this.url;
    }

    /**
     * Initializes the database connection based on the database.properties file
     *
     * @return True on success, false otherwise.
     */
    public void init(String serverName) {

        Properties properties = new Properties();

        this.serverName = serverName;

        try (InputStream input = getClass().getClassLoader().getResourceAsStream("database.properties")) {
            if (input == null) {
                plugin.getComponentLogger().error(Component.text("Unable to locate database.properties"), new IOException("Unable to locate database.properties. Closing plugin"));
                return;
            }

            properties.load(input);

            this.url = properties.getProperty("database.url");
            this.username = properties.getProperty("database.username");
            this.password = properties.getProperty("database.password");

        } catch (IOException e) {
            e.printStackTrace();
        }

    }

    public void connectToDatabase() {

        if (this.url == null || this.username == null || this.password == null) {
            plugin.getComponentLogger().error("Some database properties are null!");
        }

        try {
            // Configure setup
            HikariConfig config = new HikariConfig();
            config.setJdbcUrl(this.url);
            config.setUsername(this.username);
            config.setPassword(this.password);
            config.setPoolName("WorldHopper-" + serverName);
            config.setMaximumPoolSize(10);
            config.setConnectionTimeout(5_000);
            config.setDriverClassName("org.postgresql.Driver");

            this.dataSource = new HikariDataSource(config);

        } catch (Exception e) {
            plugin.getComponentLogger().error("Error occurred when connecting to database!", e);
        }
    }

    private void initializeSchema() {

        try(InputStream is = getClass().getClassLoader().getResourceAsStream("schema.sql")) {

            if (is == null) {
                throw new IllegalArgumentException("schema.sql file not found");
            }

            String sql = new String(is.readAllBytes(), StandardCharsets.UTF_8);

            try (Connection conn = this.dataSource.getConnection();
                 Statement stmt = conn.createStatement()) {
                // Split SQL by semicolon to execute individual DDL (data definition language) statements
                for (String query : sql.split(";")) {
                    String trimmed = query.trim();
                    if (!trimmed.isEmpty()) {
                        stmt.execute(trimmed);
                    }
                }

            }

        }catch (IOException | SQLException e) {
            plugin.getComponentLogger().error("Error occurred while initializing schema!", e);
        }

    }

    public void beginSession() {

        initializeSchema();

        final String REGISTER = """
                INSERT INTO server_session (session_id, server_name) VALUES (?,?);
                """;

        // Clear old server sessions with same name but different session ids
        final String CLEAR_SESSIONS = """
                DELETE FROM server_session WHERE server_name = ? and session_id <> ?;
                """;

        try (Connection c = dataSource.getConnection();
            PreparedStatement register = c.prepareStatement(REGISTER);
            PreparedStatement clearSessions = c.prepareStatement(CLEAR_SESSIONS)) {

            try {

                this.serverSession = UUID.randomUUID();

                register.setObject(1, serverSession);
                register.setString(2, serverName);

                clearSessions.setString(1, serverName);
                clearSessions.setObject(2, serverSession);

                register.executeUpdate();
                clearSessions.executeUpdate();

            } catch (SQLException | RuntimeException e) {
                String error = "Error occurred while registering server session.\nREGISTER: " + register.toString() + "\nCLEAR: " + clearSessions.toString();
                plugin.getComponentLogger().error(error, e);
            }

        } catch (SQLException | RuntimeException e) {
            plugin.getComponentLogger().error("Error occurred while registering server session.", e);
        }


    }

    public DataSource getDataSource() {
        return dataSource;
    }

    public PlayerState claimPlayerState(UUID playerID) {

        final String CLAIM = """
            INSERT INTO player_state AS p (player_uuid, owner_session)
            VALUES (?,?)
            ON CONFLICT (player_uuid)
            DO UPDATE
            SET         owner_session = ?, owner_epoch = p.owner_epoch + 1, server_name = ?
            WHERE       p.player_uuid = ?
                AND (p.owner_session IS NULL
                    OR p.owner_session = ?
                    OR NOT EXISTS (SELECT 1 FROM server_session s
                            WHERE s.session_id = p.owner_session
                            AND s.last_seen > now() - make_interval(secs => ?)))
            RETURNING inventory, held_slot, xp_level, xp_level, xp_progress, owner_epoch
            """;

        try (Connection c = dataSource.getConnection();
            PreparedStatement ps = c.prepareStatement(CLAIM)) {

            // A separate try/catch to enable printing of SQL in case of error
            try {
                // New player values
                ps.setObject(1, playerID);
                ps.setObject(2, this.serverSession);

                // Existing player update
                ps.setObject(3, this.serverSession);
                ps.setString(4, this.serverName);

                // Existing player where clause
                ps.setObject(5, playerID);
                ps.setObject(6, this.serverSession);

                ps.setInt(7, 15);

                ps.setQueryTimeout(5); // The number of seconds the server cancels the statement after

                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return null; // !rs.next() = 0 rows = not claimed
                    return new PlayerState(
                            playerID,
                            rs.getBytes("inventory"),
                            rs.getInt("held_slot"),
                            rs.getInt("xp_level"),
                            rs.getFloat("xp_progress"),
                            rs.getLong("owner_epoch")
                    );
                }

            }catch (SQLException e) {
                String error = "Error occurred while claiming player information.\nSQL: " + ps.toString();
                plugin.getComponentLogger().error(error, e);
            }
            ps.setObject(1, this.serverName);
        }catch (SQLException e) {
            plugin.getComponentLogger().error("Error occurred while claiming player information.", e);
        }

        return null;

    }

    boolean saveAndMaybeRelease(PlayerState state, boolean release, String reason) {

        final String SAVE = """
                UPDATE player_state
                    SET inventory = ?, held_slot = ?, xp_level = ?, xp_progress = ?, owner_session = CASE WHEN ? THEN NULL ELSE owner_session END,
                    updated_at = now()
                WHERE player_uuid = ? AND owner_session = ? AND owner_epoch = ?;
                """;

        final String HISTORY = """
                INSERT INTO player_state_history
                    (player_uuid, inventory, held_slot, xp_level, xp_progress, reason, server_name)
                VALUES (?,?,?,?,?,?,?);
                """;

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement save = conn.prepareStatement(SAVE);
                 PreparedStatement history = conn.prepareStatement(HISTORY)) {
                try {

                    // SAVE sets
                    save.setBytes(1, state.getInventoryBytes());
                    save.setInt(2, state.getHeldSlot());
                    save.setInt(3, state.getLevel());
                    save.setFloat(4, state.getProgress());
                    save.setBoolean(5, release);
                    save.setObject(6, state.getUuid());
                    save.setObject(7, serverSession);
                    save.setLong(8, state.getEpoch());

                    // HISTORY sets
                    history.setObject(1, state.getUuid());
                    history.setBytes(2, state.getInventoryBytes());
                    history.setInt(3, state.getHeldSlot());
                    history.setInt(4, state.getLevel());
                    history.setFloat(5, state.getProgress());
                    history.setString(6, reason);
                    history.setString(7, serverName);

                    save.executeUpdate();
                    history.executeUpdate();

                    conn.commit();
                    conn.setAutoCommit(true);
                    return true;

                }catch (SQLException | RuntimeException e) {
                    conn.rollback();

                    String error = "Error occurred while updating player information.\nSAVE: " + save.toString() + "\nHISTORY: " + history.toString();
                    plugin.getComponentLogger().error(error, e);
                    conn.setAutoCommit(true);
                    return false;
                }
            }
        }catch (SQLException | RuntimeException e) {

            plugin.getComponentLogger().error("Error occurred while updating player information.", e);
            return false;

        }

    }

    public CompletableFuture<Boolean> saveAndMaybeReleaseAsync(PlayerState state, boolean release, String reason) {
        return CompletableFuture.supplyAsync(() -> {
           return saveAndMaybeRelease(state, release, reason);
        });
    }

    public String getPlayerServerName(UUID playerID) {
        final String QUERY = """
                SELECT server_name FROM player_state p
                WHERE p.player_uuid = ?
                """;

        try (Connection conn = dataSource.getConnection()) {
            try (PreparedStatement serverQuery = conn.prepareStatement(QUERY)) {
                try {
                    serverQuery.setObject(1, playerID);

                    ResultSet result = serverQuery.executeQuery();
                    if (!result.next()) return null;
                    return result.getString("server_name");

                } catch (SQLException | RuntimeException e) {
                    String error = "Error occurred while retrieving player server name.\nSQL: " + serverQuery.toString();
                    plugin.getComponentLogger().error(error, e);
                }
            }

        } catch (SQLException e) {
            plugin.getComponentLogger().error("Error occurred while retrieving player server name.", e);
        }

        return null;
    }

    public String getServerName() {
        return this.serverName;
    }

}
