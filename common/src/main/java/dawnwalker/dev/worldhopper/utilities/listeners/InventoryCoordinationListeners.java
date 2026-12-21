package dawnwalker.dev.worldhopper.utilities.listeners;

import dawnwalker.dev.worldhopper.utilities.Database;
import dawnwalker.dev.worldhopper.utilities.PlayerState;
import net.kyori.adventure.text.Component;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class InventoryCoordinationListeners implements Listener {

    private final JavaPlugin plugin;
    private final Database database;

    private final Map<UUID, PlayerState> pendingJoins = new ConcurrentHashMap<>();
    private final Map<UUID, Long> ownedEpochs = new ConcurrentHashMap<>();


    public InventoryCoordinationListeners(JavaPlugin plugin, Database database) {
        this.plugin = plugin;
        this.database = database;
    }

    @EventHandler
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        UUID id = event.getUniqueId();
        try {
            for (int attempt = 0; attempt < 20; attempt++) {     // up to ~10 s
                PlayerState state = database.claimPlayerState(id);
                if (state != null) {
                    pendingJoins.put(id, state);
                    ownedEpochs.put(id, state.getEpoch());
                    return;                                      // allow login
                }
                Thread.sleep(500);                               // the previous server is still releasing
            }
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    Component.text("Your inventory is still being saved on another world. Try again in a few seconds."));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, Component.text("Server is shutting down."));
        }
    }



}
