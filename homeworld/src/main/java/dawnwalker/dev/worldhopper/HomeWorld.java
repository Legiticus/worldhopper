package dawnwalker.dev.worldhopper;

import dawnwalker.dev.worldhopper.listeners.PlayerJoinEvents;
import dawnwalker.dev.worldhopper.listeners.PortalListener;
import dawnwalker.dev.worldhopper.utilities.Database;
import dawnwalker.dev.worldhopper.utilities.listeners.CommonListeners;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.plugin.java.JavaPlugin;

public final class HomeWorld extends JavaPlugin {

    private final Database database = new Database(this);

    @Override
    public void onEnable() {
        var logger = getLogger();

        logger.info("Enabling WorldHopper Plugin...");
        //getServer().getPluginManager().registerEvents(new PlayerJoinEvents(this), this);
        getServer().getPluginManager().registerEvents(new PortalListener(this), this);

        logger.info("Pulling properties...");
        database.init("homeworld");

        logger.info("Connecting to database...");
        database.connectToDatabase();

        logger.info("Initializing database session...");
        database.beginSession();

        logger.info("Registering plugin channels...");
        this.getServer().getMessenger().registerOutgoingPluginChannel(this, "BungeeCord");

        logger.info("Registering  listeners...");
        this.getServer().getPluginManager().registerEvents(new CommonListeners(this, database), this);

        getComponentLogger().info(
                Component.text("Plugin Enabled", NamedTextColor.GREEN)
        );
    }

    @Override
    public void onDisable() {
        // Plugin shutdown logic
        getComponentLogger().info(
                Component.text("Plugin Disabled", NamedTextColor.RED)
        );
    }
}
