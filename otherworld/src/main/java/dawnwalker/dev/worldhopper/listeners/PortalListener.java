package dawnwalker.dev.worldhopper.listeners;

import com.google.common.io.ByteArrayDataOutput;
import com.google.common.io.ByteStreams;
import org.bukkit.Bukkit;
import org.bukkit.PortalType;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPortalEnterEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class PortalListener implements Listener {

    private final JavaPlugin plugin;

    // For future use if needed
    private final Map<UUID, Long> portalCooldowns = new HashMap<>();

    public PortalListener(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPortalEntry(EntityPortalEnterEvent event) {

        if (event.getPortalType() == PortalType.ENDER
                && event.getEntity().getWorld().getEnvironment() == World.Environment.THE_END
                && event.getEntity() instanceof Player player) {

            event.setCancelled(true);

            // Clear player state (inventory and xp)
            player.setLevel(0);
            player.setExp(0.0f);
            player.setTotalExperience(0);
            player.getInventory().clear();

            // Teleport player to world spawn to set location there
            player.teleportAsync(Bukkit.getWorlds().getFirst().getSpawnLocation()).thenAccept(success -> {
                if (success) {
                    // Send player to otherworld if inventory empty
                    ByteArrayDataOutput out = ByteStreams.newDataOutput();
                    out.writeUTF("Connect");
                    out.writeUTF("homeworld");

                    player.sendPluginMessage(this.plugin, "BungeeCord", out.toByteArray());
                }else {
                    String error = "Failed to properly transfer %s to otherworld".formatted(player.getName());
                    plugin.getComponentLogger().error(error);
                }
            });

        }

    }

}
