package dawnwalker.dev.worldHopper.listeners;

import dawnwalker.dev.worldHopper.GameConstants;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.PortalType;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPortalEnterEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class PortalListener implements Listener {

    // For future use if needed
    private final Map<UUID, Long> portalCooldowns = new HashMap<>();

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPortalEntry(EntityPortalEnterEvent event) {
        if (event.getPortalType() == PortalType.ENDER) {
            // Only fire if a player or item enters the portal
            if (event.getEntity() instanceof Player player) {
                event.setCancelled(true);
                player.teleport(GameConstants.PlayerSpawn);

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
                }

            } else if (event.getEntity() instanceof Item item) {
                event.setCancelled(true);
                item.teleport(GameConstants.PlayerSpawn);
            } else {
                return;
            }
        }else {
            return;
        }

    }

}
