package dawnwalker.dev.worldhopper.utilities.watchdogs;

import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * A generic watchdog class
 */
public class Watchdog {

    private final JavaPlugin plugin;

    public Watchdog(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * @param player       the player object that was sent. {@link Player#isConnected()} is specific to this
     *                     connection, so a player who left and rejoined does not count as "still here".
     * @param delaySeconds how long a real transfer may take
     * @param onFailed     runs on the main thread if the player is still connected after the delay
     */
    public void watchPlayerConnection(Player player, long delaySeconds, Runnable onFailed) {
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (player.isConnected()) {
                onFailed.run();
            }
        }, delaySeconds * 20L); // 20 ticks per second
    }
}
