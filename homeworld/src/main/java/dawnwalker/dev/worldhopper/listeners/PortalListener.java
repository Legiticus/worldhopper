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

    // Portal cooldowns
    private static final long PORTAL_COOLDOWN = 100; //ms

    private final Map<UUID, Long> portalCooldowns = new HashMap<>();

    private void setCooldown(UUID playerID, long durationMilliSeconds) {
        long expiry = System.currentTimeMillis() + durationMilliSeconds;
        portalCooldowns.put(playerID, expiry);
    }

    private boolean isOnCooldown(UUID playerID) {
        Long expiry = portalCooldowns.get(playerID);
        if (expiry == null) {
            return false;
        }
        if (System.currentTimeMillis() >= expiry) {
            portalCooldowns.remove(playerID);

            return false;
        }
        return true;
    }

    public PortalListener(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPortalEntry(EntityPortalEnterEvent event) {

        if (event.getPortalType() == PortalType.ENDER) {
            // Only fire if a player or item enters the portal
            if (event.getEntity() instanceof Player player && ! player.getInventory().isEmpty()) {

                event.setCancelled(true);

                if (!isOnCooldown(player.getUniqueId())) {

                    setCooldown(player.getUniqueId(), PORTAL_COOLDOWN);

                    player.teleport(GameConstants.HOMEWORLD_SPAWN);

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
                item.teleport(GameConstants.HOMEWORLD_SPAWN);
            }
        }else {
            // Cancel all other portal events in homeworld
            event.setCancelled(true);
        }

    }

}
