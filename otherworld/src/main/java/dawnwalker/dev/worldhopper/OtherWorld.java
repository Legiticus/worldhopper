package dawnwalker.dev.worldhopper;

import dawnwalker.dev.worldhopper.listeners.PortalListener;
import dawnwalker.dev.worldhopper.utilities.Database;
import dawnwalker.dev.worldhopper.utilities.listeners.InventoryCoordinationListeners;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.plugin.java.JavaPlugin;

public final class OtherWorld extends JavaPlugin {

    private final Database database = new Database(this);

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(new PortalListener(this), this);
        var logger = getLogger();

        logger.info("Enabling WorldHopper Plugin...");

        logger.info("Pulling properties...");
        database.init("otherworld");

        logger.info("Connecting to database...");
        database.connectToDatabase();

        logger.info("Initializing database session...");
        database.beginSession();

        logger.info("Registering plugin channels...");
        this.getServer().getMessenger().registerOutgoingPluginChannel(this, "BungeeCord");

        logger.info("Registering inventory coordination listeners...");
        this.getServer().getPluginManager().registerEvents(new InventoryCoordinationListeners(this, database), this);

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
