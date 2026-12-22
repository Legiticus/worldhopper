package dawnwalker.dev.worldhopper.listeners;

import dawnwalker.dev.worldhopper.utilities.Database;
import dawnwalker.dev.worldhopper.utilities.TransferUtilities;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.plugin.java.JavaPlugin;

public class PlayerJoinEvents implements Listener {

    private JavaPlugin plugin;
    private Database database;

    public PlayerJoinEvents(JavaPlugin plugin, Database database) {
        this.plugin = plugin;
        this.database = database;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        // Query for player world
        String serverName = database.getPlayerServerName(event.getUniqueId());

        if (serverName != "homeworld") {
        }
    }

}
