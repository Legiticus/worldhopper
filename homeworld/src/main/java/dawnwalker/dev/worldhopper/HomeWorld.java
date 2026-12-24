package dawnwalker.dev.worldhopper;

import dawnwalker.dev.worldhopper.listeners.BlockEvents;
import dawnwalker.dev.worldhopper.listeners.PortalListener;
import dawnwalker.dev.worldhopper.utilities.Database;
import dawnwalker.dev.worldhopper.utilities.listeners.CommonListeners;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.concurrent.TimeUnit;

public final class HomeWorld extends JavaPlugin {

    private Database database;
    private CommonListeners listeners;

    @Override
    public void onEnable() {
        var logger = getLogger();

        logger.info("Enabling WorldHopper Plugin...");
        getServer().getPluginManager().registerEvents(new PortalListener(this), this);
        getServer().getPluginManager().registerEvents(new BlockEvents(), this);

        // Created here (not in a field initializer) so the plugin logger is guaranteed to exist
        database = new Database(getSLF4JLogger());

        logger.info("Pulling properties...");
        boolean ready = database.init("homeworld");

        logger.info("Connecting to database...");
        ready = ready && database.connectToDatabase();

        logger.info("Initializing database session...");
        ready = ready && database.beginSession();

        if (!ready) {
            // Without a session every claim would fail anyway; refuse logins loudly instead of half-working.
            getComponentLogger().error(Component.text(
                    "Database unavailable: refusing all logins until the server is restarted", NamedTextColor.RED));
            getServer().getPluginManager().registerEvents(new RefuseAllLogins(), this);
            return;
        }

        logger.info("Registering plugin channels...");
        this.getServer().getMessenger().registerOutgoingPluginChannel(this, "BungeeCord");

        logger.info("Registering listeners...");
        listeners = new CommonListeners(this, database);
        this.getServer().getPluginManager().registerEvents(listeners, this);
        listeners.start(); // heartbeat + autosave

        getComponentLogger().info(
                Component.text("Plugin Enabled", NamedTextColor.GREEN)
        );
    }

    @Override
    public void onDisable() {
        // Paper disables plugins BEFORE kicking players on shutdown, so quit events never reach us: save here.
        if (listeners != null) {
            listeners.shutdown();
        }
        if (database != null) {
            database.endSession();              // releases anything still owned (FK ON DELETE SET NULL)
            database.close(5, TimeUnit.SECONDS);
        }

        getComponentLogger().info(
                Component.text("Plugin Disabled", NamedTextColor.RED)
        );
    }

    private static final class RefuseAllLogins implements Listener {
        @EventHandler(priority = EventPriority.LOWEST)
        public void onPreLogin(AsyncPlayerPreLoginEvent event) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    Component.text("This world's database is unavailable. Please try again later."));
        }
    }
}
