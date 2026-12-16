package dawnwalker.dev.worldHopper;

import dawnwalker.dev.worldHopper.listeners.PortalListener;
import dawnwalker.dev.worldHopper.utilities.Database;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.plugin.java.JavaPlugin;

public final class WorldHopper extends JavaPlugin {

    private final Database database = new Database(this);

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(new PortalListener(), this);
        var logger = getLogger();

        logger.info("Enabling WorldHopper Plugin...");

        logger.info("Pulling properties...");
        database.init();

        logger.info("Connecting to database...");
        database.connectToDatabase();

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
