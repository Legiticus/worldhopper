package dawnwalker.dev.worldhopper.utilities.listeners;

import dawnwalker.dev.worldhopper.utilities.Database;
import dawnwalker.dev.worldhopper.utilities.GameConstants;
import dawnwalker.dev.worldhopper.utilities.PlayerState;
import dawnwalker.dev.worldhopper.utilities.TransferUtilities;
import dawnwalker.dev.worldhopper.utilities.watchdogs.ServerTransferWatchdog;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.PortalType;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPortalEnterEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

public class CommonListeners implements Listener {

    private final JavaPlugin plugin;
    private final Database database;

    private final Map<UUID, PlayerState> pendingJoins = new ConcurrentHashMap<>();
    private final Map<UUID, Long> ownedEpochs = new ConcurrentHashMap<>();
    private final Set<UUID> transferring = new HashSet<>();

    public CommonListeners(JavaPlugin plugin, Database database) {
        this.plugin = plugin;
        this.database = database;
    }

    public static void applyState(Player player, PlayerState state) {

        PlayerInventory inv = player.getInventory();

        // Update player inventory
        if (state.getInventoryBytes() != null) {
            inv.setContents(ItemStack.deserializeItemsFromBytes(state.getInventoryBytes()));
        }else {
            inv.setContents(new ItemStack[]{});
        }

        // Update player held hand
        inv.setHeldItemSlot(state.getHeldSlot());

        // Set player experience
        player.setLevel(state.getLevel());
        player.setExp(state.getProgress());

    }

    private PlayerState generateState(Player player) {

        UUID playerID = player.getUniqueId();
        PlayerInventory inv = player.getInventory();

        return new PlayerState(
                playerID,
                ItemStack.serializeItemsAsBytes(inv.getContents()),
                inv.getHeldItemSlot(),
                player.getLevel(),
                player.getExp(),
                ownedEpochs.get(playerID)
        );

    }

    @EventHandler
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        UUID id = event.getUniqueId();
        try {
            for (int attempt = 0; attempt < 10; attempt++) {     // up to ~5 s
                PlayerState state = database.claimPlayerState(id);
                if (state != null) {
                    pendingJoins.put(id, state);
                    ownedEpochs.put(id, state.getEpoch());
                    return;                                      // allow login
                }
                Thread.sleep(500);                               // the previous server is still releasing
            }
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    Component.text("There was an error processing your inventory. Try again in a few seconds."));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, Component.text("Server is shutting down."));
        }
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {

        Player player = event.getPlayer();

        PlayerState state = pendingJoins.remove(player.getUniqueId());

        if (state == null) {
            player.kick(Component.text("Inventory not loaded, please rejoin."));
            return;
        }else{
            applyState(player, state);
        }


    }

    private void transferPlayerAsync(Player player, String serverName, Location resetLocation) {

        PlayerState state = generateState(player);
        TransferUtilities.clearPlayer(player);
        TransferUtilities.clearPlayerEffects(player);

        CompletableFuture<Boolean> teleportPlayer = player.teleportAsync(resetLocation);

        CompletableFuture<Boolean> successFuture = teleportPlayer.thenCompose((teleported) -> {
            if (!teleported) {
                final String error = "Failed to reset player location [\"" + player.getName() + "\"] on portal transfer!";
                plugin.getComponentLogger().error(error);

                return CompletableFuture.completedFuture(false);
            }

            return database.saveAndMaybeReleaseAsync(state, true, "TRANSFER");
        });

        successFuture.thenAccept(
                (success) -> {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        try {
                            if (success) {
                                TransferUtilities.transferPlayer(this.plugin, player, serverName);
                                return;
                            }else {
                                final String error = "Failed to save and release player [\"" + player.getName() + "\"] state on portal transfer!";
                                plugin.getComponentLogger().error(error);
                            }
                        }catch (Exception e) {
                            final String error = "Failed to save and transfer [\"" + player.getName() + "\"] state on portal transfer!";
                            plugin.getComponentLogger().error(error, e);
                        }

                        // On failure, undo
                        applyState(player, state);
                        transferring.remove(player.getUniqueId());

                    });
                }
        );

        ServerTransferWatchdog watchdog = new ServerTransferWatchdog(plugin, database);

        watchdog.checkAndRestoreTransferAfterDelay(player, ownedEpochs, 7);

    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPortalEntry(EntityPortalEnterEvent event) {

        if (event.getEntity() instanceof Player player) {

            // Not the most elegant way, but works for the prototype. Consider adding to the tech debt backlog.
            if (database.getServerName().equals("otherworld")) {
                if (event.getPortalType() == PortalType.ENDER
                        && event.getEntity().getWorld().getEnvironment() == World.Environment.THE_END) {

                    event.setCancelled(true);

                    // Ensure transferring players do not receive multiple transfer requests
                    if (!transferring.add(player.getUniqueId())) return;

                    transferPlayerAsync(player, "homeworld", Bukkit.getWorlds().getFirst().getSpawnLocation());

                }
            } else if (database.getServerName().equals("homeworld")) {

                // Cancels all portal events
                event.setCancelled(true);

                // Ensure transferring players do not receive multiple transfer requests
                if (!transferring.add(player.getUniqueId())) return;

                if (event.getPortalType() == PortalType.ENDER) {
                    transferPlayerAsync(player, "otherworld", GameConstants.HOMEWORLD_SPAWN);
                }

            }

        }

    }


    @EventHandler
    public void onPlayerDisconnect(PlayerQuitEvent event) {

        Player player = event.getPlayer();

        if (transferring.remove(player.getUniqueId())) {
            return; // Already being handled by portal transfer event
        }

        PlayerState state = generateState(player);

        CompletableFuture<Boolean> successFuture = database.saveAndMaybeReleaseAsync(state, false, "QUIT");

        successFuture.thenAccept(
                (success) -> {
                    try {
                        if (!success) {
                            final String error = "Failed to save player [\"" + player.getName() + "\"] state on quit!";
                            plugin.getComponentLogger().error(error);
                        }
                    }catch (Exception e) {
                        final String error = "Failed to save player state on quit [\"" + player.getName() + "\"] state on quit!";
                        plugin.getComponentLogger().error(error, e);
                    }
                }
        );

    }

}
