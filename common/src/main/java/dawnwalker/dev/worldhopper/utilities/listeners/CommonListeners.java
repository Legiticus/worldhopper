package dawnwalker.dev.worldhopper.utilities.listeners;

import dawnwalker.dev.worldhopper.utilities.Database;
import dawnwalker.dev.worldhopper.utilities.GameConstants;
import dawnwalker.dev.worldhopper.utilities.PlayerState;
import dawnwalker.dev.worldhopper.utilities.TransferUtilities;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.PortalType;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPortalEnterEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

public class CommonListeners implements Listener {

    private final JavaPlugin plugin;
    private final Database database;

    private final Map<UUID, PlayerState> pendingJoins = new ConcurrentHashMap<>();
    private final Map<UUID, Long> ownedEpochs = new ConcurrentHashMap<>();
    private final List<UUID> transferring = new ArrayList<>();

    public CommonListeners(JavaPlugin plugin, Database database) {
        this.plugin = plugin;
        this.database = database;
    }

    /*
    public CommonListeners(JavaPlugin plugin, Database database, Consumer<EntityPortalEnterEvent> portalTransferFunction) {
        this.plugin = plugin;
        this.database = database;
    }
    */

    protected void applyState(Player player, PlayerState state) {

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

    protected PlayerState generateState(Player player) {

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

    @EventHandler
    public void onPortalEntry(EntityPortalEnterEvent event) {

        if (event.getEntity() instanceof Player player) {

            // Not the most elegant way, but works for the prototype. Consider adding to the tech debt backlog.
            if (database.getServerName().equals("otherworld")) {
                if (event.getPortalType() == PortalType.ENDER
                        && event.getEntity().getWorld().getEnvironment() == World.Environment.THE_END) {

                    event.setCancelled(true);

                    // Teleport player to world spawn to set location there
                    player.teleportAsync(Bukkit.getWorlds().getFirst().getSpawnLocation()).thenAccept(result -> {
                        if (result) {
                            // Send player to otherworld if inventory empty
                            transferring.add(player.getUniqueId());
                            PlayerState state = generateState(player);
                            TransferUtilities.clearPlayer(player);

                            CompletableFuture<Boolean> successFuture = database.saveAndMaybeReleaseAsync(state, true, "TRANSFER");

                            successFuture.thenAccept(
                                    (success) -> {
                                        if (success) {
                                            TransferUtilities.transferPlayer(this.plugin, player, "homeworld");
                                        }else {
                                            final String error = "Failed to save player [\"" + player.getName() + "\"] state on portal transfer!";
                                            plugin.getComponentLogger().error(error);
                                        }
                                    }
                            );
                        }else {
                            String error = "Failed to properly transfer %s to otherworld".formatted(player.getName());
                            plugin.getComponentLogger().error(error);
                        }
                    });
                }
            } else if (database.getServerName().equals("homeworld")) {

                event.setCancelled(true);

                // If player has items in their inventory
                if (!player.getInventory().isEmpty()) {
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
                    return;
                }

                // Send player to otherworld if inventory empty
                player.teleport(GameConstants.HOMEWORLD_SPAWN);
                transferring.add(player.getUniqueId());
                PlayerState state = generateState(player);
                TransferUtilities.clearPlayer(player);

                CompletableFuture<Boolean> successFuture = database.saveAndMaybeReleaseAsync(state, true, "TRANSFER");

                successFuture.thenAccept(
                        (success) -> {
                            try {
                                if (success) {
                                    TransferUtilities.transferPlayer(this.plugin, player, "otherworld");
                                }else {
                                    final String error = "Failed to save player [\"" + player.getName() + "\"] state on portal transfer!";
                                    plugin.getComponentLogger().error(error);
                                }
                            }catch (Exception e) {
                                final String error = "Failed to save and transfer [\"" + player.getName() + "\"] state on portal transfer!";
                                plugin.getComponentLogger().error(error, e);
                            }
                        }
                );

                TransferUtilities.transferPlayer(this.plugin, player, "otherworld");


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
