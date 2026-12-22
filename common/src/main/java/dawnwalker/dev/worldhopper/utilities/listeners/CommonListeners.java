package dawnwalker.dev.worldhopper.utilities.listeners;

import dawnwalker.dev.worldhopper.utilities.Database;
import dawnwalker.dev.worldhopper.utilities.GameConstants;
import dawnwalker.dev.worldhopper.utilities.PlayerState;
import dawnwalker.dev.worldhopper.utilities.SaveResult;
import dawnwalker.dev.worldhopper.utilities.TransferUtilities;
import dawnwalker.dev.worldhopper.utilities.watchdogs.ServerTransferWatchdog;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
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
import java.util.concurrent.*;

/**
 * Keeps each player's inventory/XP in sync with the database while they move between servers.
 * <p>
 * Threading rules: Bukkit objects are only touched on the main thread; database calls only run on the
 * {@link Database} executor (or the async pre-login thread). Results come back to the main thread via
 * {@code runTask}.
 * <p>
 * Life of a player on this server:
 * <ol>
 *     <li>Pre-login (async): wait for any save of this player still in flight here, then claim the row.</li>
 *     <li>Join: apply the claimed state. A claim whose join never happens is released after a timeout.</li>
 *     <li>While online: autosave without releasing.</li>
 *     <li>Leaving: by portal (save + release, then Connect; the watchdog restores them if the hop fails),
 *     by quitting (save + release), or by shutdown (synchronous save + release in {@link #shutdown()}).</li>
 * </ol>
 */
public class CommonListeners implements Listener {

    /** How long a portal hop may take before the watchdog assumes it failed. */
    private static final long TRANSFER_TIMEOUT_SECONDS = 10;
    /** How long a claim made in pre-login waits for the matching join before it is released. */
    private static final long PENDING_JOIN_TIMEOUT_SECONDS = 30;
    private static final long AUTOSAVE_SECONDS = 60;
    /** Longest a pre-login waits for this server's in-flight save of the same player. */
    private static final long PENDING_SAVE_WAIT_SECONDS = 5;

    private final JavaPlugin plugin;
    private final Database database;
    private final ServerTransferWatchdog watchdog;

    /** Claimed in pre-login, applied on join. */
    private final Map<UUID, PlayerState> pendingJoins = new ConcurrentHashMap<>();
    /** Epoch of every player this server currently owns. Absent = we must not save this player. */
    private final Map<UUID, Long> ownedEpochs = new ConcurrentHashMap<>();
    /** Players whose portal transfer is in progress. A Set: one entry per player, no matter how often the portal fires. */
    private final Set<UUID> transferring = ConcurrentHashMap.newKeySet();
    /** Saves still running per player; pre-login and shutdown wait for these. */
    private final Map<UUID, CompletableFuture<SaveResult>> pendingSaves = new ConcurrentHashMap<>();
    /** Fingerprint of the last saved state, so autosave skips players who haven't changed. */
    private final Map<UUID, Integer> lastSavedFingerprint = new ConcurrentHashMap<>();

    private volatile boolean shuttingDown = false;

    public CommonListeners(JavaPlugin plugin, Database database) {
        this.plugin = plugin;
        this.database = database;
        this.watchdog = new ServerTransferWatchdog(plugin);
    }

    /** Starts the heartbeat and autosave tasks. Call once from onEnable after the session was registered. */
    public void start() {
        plugin.getServer().getAsyncScheduler().runAtFixedRate(plugin, task -> database.heartbeat(),
                Database.HEARTBEAT_SECONDS, Database.HEARTBEAT_SECONDS, TimeUnit.SECONDS);

        long autosaveTicks = AUTOSAVE_SECONDS * 20L;
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::autosaveAll, autosaveTicks, autosaveTicks);
    }

    // ------------------------------------------------------------------------------------------------------------
    // State helpers
    // ------------------------------------------------------------------------------------------------------------

    public static void applyState(Player player, PlayerState state) {

        PlayerInventory inv = player.getInventory();

        // Update player inventory
        if (state.getInventoryBytes() != null) {
            inv.setContents(ItemStack.deserializeItemsFromBytes(state.getInventoryBytes()));
        } else {
            inv.clear(); // brand-new player: nothing stored yet
        }

        // Update player held hand
        inv.setHeldItemSlot(state.getHeldSlot());

        // Set player experience
        player.setLevel(state.getLevel());
        player.setExp(state.getProgress());

    }

    /** @return the player's current state with our epoch, or null if this server doesn't own the player. */
    private PlayerState generateState(Player player) {

        UUID playerID = player.getUniqueId();
        Long epoch = ownedEpochs.get(playerID);
        if (epoch == null) {
            return null;
        }

        PlayerInventory inv = player.getInventory();

        return new PlayerState(
                playerID,
                ItemStack.serializeItemsAsBytes(inv.getContents()),
                inv.getHeldItemSlot(),
                player.getLevel(),
                player.getExp(),
                epoch
        );

    }

    private static int fingerprint(PlayerState state) {
        return Objects.hash(Arrays.hashCode(state.getInventoryBytes()), state.getHeldSlot(),
                state.getLevel(), state.getProgress());
    }

    /** Registers an in-flight save so pre-login and shutdown can wait for it. Never completes exceptionally. */
    private CompletableFuture<SaveResult> trackSave(UUID id, PlayerState state, CompletableFuture<SaveResult> save) {
        CompletableFuture<SaveResult> safe = save.handle((result, error) -> {
            if (error != null) {
                plugin.getComponentLogger().error("Save of {} failed unexpectedly", id, error);
                return SaveResult.ERROR;
            }
            if (result == SaveResult.SAVED) {
                lastSavedFingerprint.put(id, fingerprint(state));
            }
            return result;
        });

        // Several saves may overlap (e.g. an autosave and the quit save): wait for all of them.
        pendingSaves.merge(id, safe, (previous, current) -> previous.thenCombine(current, (a, b) -> b));
        safe.whenComplete((r, e) -> pendingSaves.computeIfPresent(id, (k, f) -> f.isDone() ? null : f));
        return safe;
    }

    /** Blocks (async threads only) until this server's saves of the player are done, or the timeout passes. */
    private void awaitPendingSave(UUID id, long timeoutSeconds) throws InterruptedException {
        CompletableFuture<SaveResult> inFlight = pendingSaves.get(id);
        if (inFlight == null) return;
        try {
            inFlight.get(timeoutSeconds, TimeUnit.SECONDS);
        } catch (ExecutionException | TimeoutException e) {
            plugin.getComponentLogger().warn("Still saving {} after {}s; claiming anyway", id, timeoutSeconds);
        }
    }

    /** Runs on the main thread, unless the plugin is already disabled (then the callback is dropped). */
    private void onMainThread(Runnable task) {
        if (plugin.isEnabled() && !shuttingDown) {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Joining
    // ------------------------------------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return; // another plugin already refused the login: don't claim
        }
        UUID id = event.getUniqueId();
        if (shuttingDown) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, Component.text("Server is shutting down."));
            return;
        }

        try {
            // A quick rejoin can arrive before our own quit save committed; claiming first would read old data.
            awaitPendingSave(id, PENDING_SAVE_WAIT_SECONDS);

            for (int attempt = 0; attempt < 10; attempt++) {     // up to ~5 s
                PlayerState state = database.claimPlayerState(id);
                if (state != null) {
                    pendingJoins.put(id, state);
                    ownedEpochs.put(id, state.getEpoch());
                    expireUnusedClaim(id, state);
                    return;                                      // allow login
                }
                Thread.sleep(500);                               // the previous server is still releasing
            }
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    Component.text("There was an error processing your inventory. Try again in a few seconds."));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, Component.text("Server is shutting down."));
        } catch (RuntimeException e) {
            // An exception escaping this handler would let the login continue with no claim.
            plugin.getComponentLogger().error("Pre-login of {} failed", id, e);
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    Component.text("There was an error processing your inventory. Try again in a few seconds."));
        }
    }

    /** If the join for this claim never happens (login refused later, connection dropped), give the lease back. */
    private void expireUnusedClaim(UUID id, PlayerState claimed) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (pendingJoins.remove(id, claimed)) {
                ownedEpochs.remove(id, claimed.getEpoch());
                plugin.getComponentLogger().warn("Claim of {} was never used; releasing it", id);
                database.releaseIfOwnedAsync(id, claimed.getEpoch());
            }
        }, PENDING_JOIN_TIMEOUT_SECONDS * 20L);
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {

        Player player = event.getPlayer();
        UUID id = player.getUniqueId();

        PlayerState state = pendingJoins.remove(id);

        if (state == null) {
            ownedEpochs.remove(id); // nothing claimed for this join: make sure we never save it
            player.kick(Component.text("Inventory not loaded, please rejoin."));
            return;
        }

        applyState(player, state);
        lastSavedFingerprint.put(id, fingerprint(state));
    }

    // ------------------------------------------------------------------------------------------------------------
    // Portal transfers
    // ------------------------------------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPortalEntry(EntityPortalEnterEvent event) {

        if (event.getEntity() instanceof Player player) {

            // Not the most elegant way, but works for the prototype. Consider adding to the tech debt backlog.
            if (database.getServerName().equals("otherworld")) {
                if (event.getPortalType() == PortalType.ENDER
                        && event.getEntity().getWorld().getEnvironment() == World.Environment.THE_END) {

                    // Cancel every call: the portal fires once per portal block touched, every tick
                    event.setCancelled(true);

                    // Ensure transferring players do not receive multiple transfer requests
                    if (!transferring.add(player.getUniqueId())) return;

                    transferPlayer(player, "homeworld", Bukkit.getWorlds().getFirst().getSpawnLocation());

                }
            } else if (database.getServerName().equals("homeworld")) {

                // Cancels all portal events
                event.setCancelled(true);

                // Non-ender portals and players carrying items are already cancelled by PortalListener (LOWEST),
                // so with ignoreCancelled they never get here. Check the type anyway so a non-ender portal can
                // never leave a stale 'transferring' entry.
                if (event.getPortalType() != PortalType.ENDER) return;

                // Ensure transferring players do not receive multiple transfer requests
                if (!transferring.add(player.getUniqueId())) return;

                transferPlayer(player, "otherworld", GameConstants.HOMEWORLD_SPAWN);

            }

        }

    }

    /** Main thread. The caller has already added the player to {@link #transferring}. */
    private void transferPlayer(Player player, String serverName, Location resetLocation) {

        UUID id = player.getUniqueId();

        PlayerState state = generateState(player);
        if (state == null || shuttingDown) {
            transferring.remove(id);
            plugin.getComponentLogger().error("Cannot transfer {}: this server does not own their data", player.getName());
            return;
        }

        TransferUtilities.clearPlayer(player);
        TransferUtilities.clearPlayerEffects(player);

        CompletableFuture<SaveResult> save = player.teleportAsync(resetLocation)
                .thenCompose(teleported -> {
                    if (!teleported) {
                        plugin.getComponentLogger().error("Failed to reset player location [\"{}\"] on portal transfer!",
                                player.getName());
                        return CompletableFuture.completedFuture(SaveResult.ERROR);
                    }
                    return database.saveAndMaybeReleaseAsync(state, true, "TRANSFER");
                });

        trackSave(id, state, save).thenAccept(result -> onMainThread(() -> onTransferSaved(player, serverName, state, result)));

    }

    /** Main thread. */
    private void onTransferSaved(Player player, String serverName, PlayerState state, SaveResult result) {

        UUID id = player.getUniqueId();
        boolean stillHere = player.isConnected();

        switch (result) {
            case SAVED -> {
                // Saved and released: this server no longer owns the player.
                ownedEpochs.remove(id, state.getEpoch());
                if (!stillHere) {
                    return; // left while saving; nothing else to do, the data is safe
                }
                TransferUtilities.transferPlayer(this.plugin, player, serverName);
                watchdog.watch(player, TRANSFER_TIMEOUT_SECONDS, () -> recoverFailedTransfer(player, serverName));
            }
            case REJECTED -> {
                // Another server owns this player now, so our copy is stale. Restoring it would duplicate items.
                ownedEpochs.remove(id, state.getEpoch());
                plugin.getComponentLogger().error("Transfer save of {} was rejected: the player is owned elsewhere",
                        player.getName());
                if (stillHere) {
                    transferring.remove(id);
                    player.kick(Component.text("Your player data is in use on another server. Please reconnect.",
                            NamedTextColor.RED));
                }
            }
            case ERROR -> {
                // Rolled back: we still own the player with the same epoch.
                if (stillHere) {
                    applyState(player, state);
                    transferring.remove(id);
                    player.sendMessage(Component.text("The portal failed to save your inventory. Try again.",
                            NamedTextColor.RED));
                } else {
                    // They left while we were saving; their quit save was skipped, so retry with the captured state.
                    ownedEpochs.remove(id, state.getEpoch());
                    trackSave(id, state, database.saveAndMaybeReleaseAsync(state, true, "QUIT"));
                }
            }
        }
    }

    /** Main thread. The hop was sent but the player is still here: the target was unreachable or refused them. */
    private void recoverFailedTransfer(Player player, String serverName) {
        UUID id = player.getUniqueId();
        if (!transferring.contains(id)) return;

        plugin.getComponentLogger().warn("{} is still here {}s after transferring to {}; restoring their state",
                player.getName(), TRANSFER_TIMEOUT_SECONDS, serverName);
        player.sendMessage(Component.text("Could not reach " + serverName + ". Restoring your inventory...",
                NamedTextColor.YELLOW));

        // We released the player when saving, so claim them back; the stored row is exactly what they carried.
        database.claimPlayerStateAsync(id).thenAccept(state -> onMainThread(() -> {
            if (!player.isConnected()) {
                // Left while we were reclaiming: hand the lease straight back.
                if (state != null) database.releaseIfOwnedAsync(id, state.getEpoch());
                return;
            }
            transferring.remove(id);
            if (state == null) {
                player.kick(Component.text("Your player data is in use on another server. Please reconnect.",
                        NamedTextColor.RED));
                return;
            }
            ownedEpochs.put(id, state.getEpoch());
            applyState(player, state);
            lastSavedFingerprint.put(id, fingerprint(state));
        }));
    }

    // ------------------------------------------------------------------------------------------------------------
    // Leaving
    // ------------------------------------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerDisconnect(PlayerQuitEvent event) {

        Player player = event.getPlayer();
        UUID id = player.getUniqueId();

        pendingJoins.remove(id);

        if (transferring.remove(id)) {
            return; // The portal transfer flow owns this player's save
        }

        PlayerState state = generateState(player);
        ownedEpochs.remove(id);
        lastSavedFingerprint.remove(id);
        if (state == null) {
            return; // not owned here (never claimed, or the claim was lost): saving would be rejected anyway
        }

        // Release on quit: the data is saved, and server_name still routes the player back here.
        trackSave(id, state, database.saveAndMaybeReleaseAsync(state, true, "QUIT")).thenAccept(result -> {
            if (!result.saved()) {
                plugin.getComponentLogger().error("Failed to save player [\"{}\"] state on quit: {}", player.getName(), result);
            }
        });

    }

    /** Main thread, every {@link #AUTOSAVE_SECONDS}. Saves changed players without releasing them. */
    private void autosaveAll() {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            if (transferring.contains(id) || pendingSaves.containsKey(id)) continue;

            PlayerState state = generateState(player);
            if (state == null || Objects.equals(lastSavedFingerprint.get(id), fingerprint(state))) continue;

            trackSave(id, state, database.saveAndMaybeReleaseAsync(state, false, "AUTOSAVE"))
                    .thenAccept(result -> {
                        if (result != SaveResult.REJECTED) return;
                        // Someone else claimed this player while they are playing here: stop them diverging.
                        onMainThread(() -> {
                            if (player.isConnected() && ownedEpochs.remove(id, state.getEpoch())) {
                                player.kick(Component.text("Your player data is in use on another server. Please reconnect.",
                                        NamedTextColor.RED));
                            }
                        });
                    });
        }
    }

    /**
     * Saves and releases every online player synchronously, then waits for in-flight saves.
     * <p>
     * Must be called from onDisable: Paper disables plugins <em>before</em> it kicks players on shutdown, so
     * {@link PlayerQuitEvent} never reaches this listener during a stop.
     */
    public void shutdown() {
        shuttingDown = true;

        for (Player player : plugin.getServer().getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            if (transferring.contains(id)) continue; // its transfer save is already in pendingSaves

            PlayerState state = generateState(player);
            ownedEpochs.remove(id);
            if (state == null) continue;

            SaveResult result = database.saveAndMaybeRelease(state, true, "SHUTDOWN"); // synchronous on purpose
            if (!result.saved()) {
                plugin.getComponentLogger().error("Failed to save player [\"{}\"] on shutdown: {}", player.getName(), result);
            }
        }

        CompletableFuture<?>[] inFlight = pendingSaves.values().toArray(new CompletableFuture<?>[0]);
        try {
            CompletableFuture.allOf(inFlight).get(PENDING_SAVE_WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            plugin.getComponentLogger().warn("{} save(s) still running at shutdown", inFlight.length);
        }
    }

}
