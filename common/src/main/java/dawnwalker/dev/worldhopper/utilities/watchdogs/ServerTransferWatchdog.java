package dawnwalker.dev.worldhopper.utilities.watchdogs;

import dawnwalker.dev.worldhopper.utilities.Database;
import dawnwalker.dev.worldhopper.utilities.PlayerState;
import dawnwalker.dev.worldhopper.utilities.listeners.CommonListeners;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Map;
import java.util.UUID;

public class ServerTransferWatchdog {

    private final JavaPlugin plugin;
    private final Database database;

    public ServerTransferWatchdog(JavaPlugin plugin, Database database) {
        this.plugin = plugin;
        this.database = database;
    }

    public void checkAndRestoreTransferAfterDelay(Player player, Map<UUID, Long> ownedEpochs, long delaySeconds) {
        UUID playerID = player.getUniqueId();

        // Schedule the watchdog check (3s = 60 ticks at 20 ticks per second)
        Bukkit.getScheduler().runTaskLaterAsynchronously(plugin, () -> {
           Player target = Bukkit.getPlayer(playerID); // Return null if player logged off

            if (target != null && target.isConnected()) {
                target.sendMessage("Transfer failed or timed out. Re-claiming player state.");
                PlayerState state = database.claimPlayerState(playerID);
                if (state == null) {
                    String error = "Failed to re-claim player state after failed attempted transfer";
                    plugin.getComponentLogger().error(error);
                    target.kick(Component.text(error, NamedTextColor.RED));
                    return;
                }
                ownedEpochs.put(playerID, state.getEpoch());
                CommonListeners.applyState(player, state);
            }
        }, (delaySeconds * 20)); // Convert seconds to ticks
    }
}
