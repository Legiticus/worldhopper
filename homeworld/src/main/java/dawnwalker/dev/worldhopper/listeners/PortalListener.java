package dawnwalker.dev.worldhopper.listeners;

import com.google.common.io.ByteArrayDataOutput;
import com.google.common.io.ByteStreams;
import dawnwalker.dev.worldhopper.utilities.GameConstants;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.PortalType;
import org.bukkit.entity.Item;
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

        // Canceling event so no portal transfers work
        event.setCancelled(true);

        if (event.getPortalType() == PortalType.ENDER) {
            // Only fire if a player or item enters the portal
            if (event.getEntity() instanceof Player player) {
                player.teleport(GameConstants.HOMEWORLD_SPAWN);

                // If player has items in their inventory
                if (!player.getInventory().isEmpty()) {
                    player.sendMessage(
                            MiniMessage.miniMessage().deserialize(
                                    "<bold>One may not carry burdens to an unconquered world.</bold>"
                            )
                    );

                    // Play sound for player
                    Sound sound = Sound.sound(
                            Key.key("minecraft:block.end_portal.spawn"),
                            Sound.Source.MASTER,
                            1F,
                            1F
                    );

                    player.playSound(sound, Sound.Emitter.self());
                    return;
                }

                // Send player to otherworld if inventory empty
                ByteArrayDataOutput out = ByteStreams.newDataOutput();
                out.writeUTF("Connect");
                out.writeUTF("otherworld");

                player.sendPluginMessage(this.plugin, "BungeeCord", out.toByteArray());

            } else if (event.getEntity() instanceof Item item) {
                event.setCancelled(true);
                item.teleport(GameConstants.HOMEWORLD_SPAWN);
            } else {
                return;
            }
        }else {
            return;
        }

    }

}
