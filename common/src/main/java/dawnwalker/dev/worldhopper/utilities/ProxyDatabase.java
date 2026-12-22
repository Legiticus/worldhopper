package dawnwalker.dev.worldhopper.utilities;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.Properties;
import java.util.UUID;
import java.util.logging.Level;

public class ProxyDatabase {

    private String url;
    private String username;
    private String password;

    private Logger logger;

    private HikariDataSource dataSource;

    public ProxyDatabase(Logger logger) {
        this.logger = logger;
    }

    /**
     * Initializes the database connection based on the database.properties file
     *
     * @return True on success, false otherwise.
     */
    public void init() {

        Properties properties = new Properties();

        try (InputStream input = getClass().getClassLoader().getResourceAsStream("database.properties")) {
            if (input == null) {
                logger.error("Unable to locate database.properties", new IOException("Unable to locate database.properties. Closing plugin"));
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
            logger.error("Some database properties are null!");
        }

        try {
            // Configure setup
            HikariConfig config = new HikariConfig();
            config.setJdbcUrl(this.url);
            config.setUsername(this.username);
            config.setPassword(this.password);
            config.setPoolName("WorldHopper-Proxy");
            config.setMaximumPoolSize(10);
            config.setConnectionTimeout(5_000);
            config.setDriverClassName("org.postgresql.Driver");

            this.dataSource = new HikariDataSource(config);

        } catch (Exception e) {
            logger.error("Error occurred when connecting to database!", e);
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
            logger.error("Error occurred while initializing schema!", e);
        }

    }

    public String getPlayerServerName(UUID playerID) {
        if (dataSource == null) {
            return null;
        }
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
                    logger.error(error, e);
                }
            }

        } catch (SQLException e) {
            logger.error("Error occurred while retrieving player server name.", e);
        }

        return null;
    }

    public void close() {
        if (dataSource != null) {
            dataSource.close();
        }
    }

}
