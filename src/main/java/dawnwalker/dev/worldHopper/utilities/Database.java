package dawnwalker.dev.worldHopper.utilities;

import dawnwalker.dev.worldHopper.WorldHopper;
import net.kyori.adventure.text.Component;

import java.io.IOException;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

public class Database {

    private final WorldHopper plugin;

    private String databaseUrl;
    private String databaseUsername;
    private String databasePassword;

    private Connection connection;

    public Database(WorldHopper plugin) {
        this.plugin = plugin;
    }

    public String getDatabaseUrl() {
        return this.databaseUrl;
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
                plugin.getComponentLogger().error(Component.text("Unable to locate database.properties"), new IOException("Unable to locate database.properties. Closing plugin"));
                return;
            }

            properties.load(input);

            this.databaseUrl = properties.getProperty("database.url");
            this.databaseUsername = properties.getProperty("database.username");
            this.databasePassword = properties.getProperty("database.password");

        } catch (IOException e) {
            e.printStackTrace();
        }

    }

    public void connectToDatabase() {
        if (this.databaseUrl == null || this.databaseUsername == null || this.databasePassword == null) {
            plugin.getComponentLogger().error("Some database properties are null!");
        }

        try {
            Class.forName("org.postgresql.Driver");
            this.connection = DriverManager.getConnection(this.databaseUrl, this.databaseUsername, this.databasePassword);
        } catch (SQLException e) {
            plugin.getComponentLogger().error("Error occurred when connecting to database!", e);
        } catch (ClassNotFoundException e) {
            plugin.getComponentLogger().error("Failed to load org.postgresql.Driver!", e);
        }

    }

}
