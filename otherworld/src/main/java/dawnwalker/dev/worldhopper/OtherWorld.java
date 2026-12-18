package dawnwalker.dev.worldhopper;

import dawnwalker.dev.worldhopper.listeners.PortalListener;
import dawnwalker.dev.worldhopper.utilities.Database;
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
        database.init();

        logger.info("Connecting to database...");
        database.connectToDatabase();

        logger.info("Registering plugin channels...");
        this.getServer().getMessenger().registerOutgoingPluginChannel(this, "BungeeCord");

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
