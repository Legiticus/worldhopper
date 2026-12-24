package dawnwalker.dev.worldhopper.listeners;

import dawnwalker.dev.worldhopper.utilities.Database;
import dawnwalker.dev.worldhopper.utilities.GameConstants;
import dawnwalker.dev.worldhopper.utilities.TransferUtilities;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

public class PlayerJoinEvents implements Listener {

    private JavaPlugin plugin;

    public PlayerJoinEvents(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        // Player will always spawn on home island center
        // Non-async to prevent any possible portal transfers (might be changed as it is blocking).
        event.getPlayer().teleport(GameConstants.HOMEWORLD_SPAWN);
    }
}
