package dawnwalker.dev.worldhopper.utilities;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.Properties;

public class Database {

    private final JavaPlugin plugin;

    private String url;
    private String username;
    private String password;

    private HikariDataSource dataSource;

    private String serverName;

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

            this.dataSource = new HikariDataSource(config);

        } catch (Exception e) {
            plugin.getComponentLogger().error("Error occurred when connecting to database!", e);
        }
    }

    private void initializeSchema(String resourcePath) {

        try(InputStream is = getClass().getResourceAsStream(resourcePath)) {

            if (is == null) {
                throw new IllegalArgumentException("Schema file not found: " + resourcePath);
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

    public DataSource getDataSource() {
        return dataSource;
    }

    private static final String CLAIM = """
            UPDATE      player_state p
            SET         owner_session = ?, owner_epoch = p.owner_epoch + 1,
            WHERE       p.player_uuid = ?
                AND (p.owner_session IS NULL
                    OR p.owner_session = ?
                    OR NOT EXISTS (SELECT 1 FROM server_session s
                            WHERE s.session_id = p.owner_session
                            AND s.last_seen > now() - make_interval(secs => ?)))
            RETURNING inventory, ender_chest, xp_level, xp_level, xp_progress, owner_epoch
            """;

    public PlayerState ClaimPlayerState(Player player) {
        try (Connection c = dataSource.getConnection();
            PreparedStatement ps = c.prepareStatement(CLAIM)) {

            // A separate try/catch to enable printing of SQL in case of error
            try {
                ps.setObject(1, this.serverName);
                ps.setObject(2, player.getUniqueId());
                ps.setObject(3, this.serverName);
                ps.setInt(4, 15);
                ps.setQueryTimeout(5); // The number of seconds the server cancels the statement after

                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return null; // !rs.next() = 0 rows = not claimed
                    return new PlayerState(
                            player.getUniqueId(),
                            rs.getBytes("inventory"),
                            rs.getInt("held_slot"),
                            rs.getInt("xp_level"),
                            rs.getFloat("xp_progress")
                    );
                }

            }catch (SQLException e) {
                String error = "Error occurred while updating player information. SQL: " + ps.toString();
                plugin.getComponentLogger().error(error);
            }
            ps.setObject(1, this.serverName);
        }catch (SQLException e) {
            plugin.getComponentLogger().error("Error occurred while updating player information.", e);
        }

        return null;

    }

}
