package dawnwalker.dev.worldhopper.utilities.watchdogs;

import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Detects a portal hop that never happened.
 * <p>
 * After a transfer save succeeds the backend sends a BungeeCord "Connect", but Velocity never tells the backend
 * whether the connection to the target worked. If the target is offline (or refuses the login) the player simply
 * stays here, with an emptied inventory and no lease. The watchdog checks, on the main thread, whether this exact
 * connection is still open after a delay and if so runs the recovery callback.
 */
public class ServerTransferWatchdog {

    private final JavaPlugin plugin;

    public ServerTransferWatchdog(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * @param player       the player object that was sent. {@link Player#isConnected()} is specific to this
     *                     connection, so a player who left and rejoined does not count as "still here".
     * @param delaySeconds how long a real transfer may take
     * @param onFailed     runs on the main thread if the player is still connected after the delay
     */
    public void watch(Player player, long delaySeconds, Runnable onFailed) {
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (player.isConnected()) {
                onFailed.run();
            }
        }, delaySeconds * 20L); // 20 ticks per second
    }
}
