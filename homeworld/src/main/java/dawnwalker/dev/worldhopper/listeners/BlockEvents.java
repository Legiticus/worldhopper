package dawnwalker.dev.worldhopper.listeners;

import com.destroystokyo.paper.event.block.BlockDestroyEvent;
import dawnwalker.dev.worldhopper.utilities.GameConstants;
import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Openable;
import org.bukkit.block.data.Powerable;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.StructureGrowEvent;

import java.util.List;

public class BlockEvents implements Listener {

    private boolean isProtected(Block block) {
        Location loc = block.getLocation();
        return loc.getBlockX() <= GameConstants.HOMEWORLD_PORTAL_ISLAND_POINT2.x
                && loc.getBlockX() >= GameConstants.HOMEWORLD_PORTAL_ISLAND_POINT1.x
                && loc.getBlockZ() <= GameConstants.HOMEWORLD_PORTAL_ISLAND_POINT2.y
                && loc.getBlockZ() >= GameConstants.HOMEWORLD_PORTAL_ISLAND_POINT1.y;
    }

    private boolean isProtected(Location loc) {
        return loc.getBlockX() <= GameConstants.HOMEWORLD_PORTAL_ISLAND_POINT2.x
                && loc.getBlockX() >= GameConstants.HOMEWORLD_PORTAL_ISLAND_POINT1.x
                && loc.getBlockZ() <= GameConstants.HOMEWORLD_PORTAL_ISLAND_POINT2.y
                && loc.getBlockZ() >= GameConstants.HOMEWORLD_PORTAL_ISLAND_POINT1.y;
    }

    //--------------------------------------------
    //BLOCK PLACE EVENTS
    //--------------------------------------------

    /**
     * Fires when player places a block
     */
    @EventHandler(ignoreCancelled = true) // Can be canceled by multiblock place
    public void onBlockPlace(BlockPlaceEvent event) {
        if (isProtected(event.getBlockPlaced()) && event.getPlayer().getGameMode() != GameMode.CREATIVE) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(Component.text("You cannot place blocks here!"));
        }
    }

    /**
     * Fires when an entity tries to change a block (enderman)
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        if (!(event.getEntity() instanceof Player) && isProtected(event.getBlock())) event.setCancelled(true);
    }

    /**
     * Fires when a multiblock place occurs
     */
    @EventHandler(priority = EventPriority.LOW)
    public void onMultiBlockPlace(BlockMultiPlaceEvent event) {

        if (event.getPlayer().getGameMode() == GameMode.CREATIVE) return;

        List<Block> placedBlocks = event.getReplacedBlockStates().stream().map(BlockState::getBlock).toList();
        for (Block block : placedBlocks) {
            if (isProtected(block)) {
                event.setCancelled(true);
                event.getPlayer().sendMessage(Component.text("You cannot place blocks here!"));
                return;
            }
        }
    }

    /**
     * Fires when player empties a bucket
     */
    @EventHandler
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        if (isProtected(event.getBlock()) && event.getPlayer().getGameMode() != GameMode.CREATIVE) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(Component.text("You cannot place blocks here!"));
        }
    }

    /**
     * Fires when player places painting, items frames, etc... onto a block face
     */
    @EventHandler(ignoreCancelled = true)
    public void onHangingPlace(HangingPlaceEvent event) {
        if (isProtected(event.getEntity().getLocation())) {
            if (event.getPlayer() != null) {

                if (event.getPlayer().getGameMode() == GameMode.CREATIVE) return;

                event.getPlayer().sendMessage(Component.text("You cannot place blocks here!"));

            }
            event.setCancelled(true);
        }
    }

    //--------------------------------------------
    // BLOCK BREAK EVENTS
    //--------------------------------------------

    /**
     * Fires whenever a player breaks a block
     */
    @EventHandler
    public void onPlayerBreakBlock(BlockBreakEvent event) {
        if (isProtected(event.getBlock()) && event.getPlayer().getGameMode() != GameMode.CREATIVE) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(Component.text("You may not break blocks here!"));
        }
    }

    /**
     * Fires whenever the server intends to destroy a block (/setblock, /destroy, etc...)
     */
    @EventHandler
    public void onServerBreakBlock(BlockDestroyEvent event) {
        if (isProtected(event.getBlock())) event.setCancelled(true);
    }

    /**
     * Fires when player breaks hanging entity
     */
    @EventHandler(ignoreCancelled = true)
    public void onHangingBreak(HangingBreakEvent event) {
        if (isProtected(event.getEntity().getLocation())
        && !(event.getEntity() instanceof Player player && player.getGameMode() != GameMode.CREATIVE)) {
            event.setCancelled(true);
        }
    }

    /**
     * Fires when an entity damages an entity
     */
    @EventHandler(ignoreCancelled = true)
    public void onEntityDamageEntity(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof Hanging && isProtected(event.getEntity().getLocation())
        && !(event.getDamager() instanceof Player player && player.getGameMode() == GameMode.CREATIVE)) {
            event.setCancelled(true);
        }
    }

    // Note that I did not get specific on item frames

    //--------------------------------------------
    // LAVA AND WATER
    //--------------------------------------------

    /**
     * Fires right before block is destroyed due to fire
     */
    @EventHandler
    public void onBlockBurn(BlockBurnEvent event) {
        if (isProtected(event.getBlock())) event.setCancelled(true);
    }

    /**
     * Fires right when a block is about to catch fire
     */
    @EventHandler
    public void onBlockIgnite(BlockIgniteEvent event) {
        if (isProtected(event.getBlock())) event.setCancelled(true);
    }

    /**
     * Fires when a block spreads to a neighboring block. (could also be vines, skulk, etc...)
     */
    @EventHandler
    public void onBlockSpread(BlockSpreadEvent event) {
        if (isProtected(event.getBlock())) event.setCancelled(true);
    }

    /**
     * Fires when a block flows from a source block to an adjacent block (also accounts for dragon eggs)
     */
    @EventHandler
    public void onBlockFromTO(BlockFromToEvent event) {
        if (isProtected(event.getToBlock())) event.setCancelled(true);
    }

    //--------------------------------------------
    // PISTONS
    //--------------------------------------------

    /**
     * Fires on piston extension
     */
    @EventHandler(ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        BlockFace dir = event.getDirection();

        // Check space right in front of piston
        if (isProtected(event.getBlock().getRelative(dir))) {
            event.setCancelled(true);
            return;
        }

        // Check blocks moved by piston (moved block and its destination)
        for (Block block : event.getBlocks()) {
            if (isProtected(block) || isProtected(block.getRelative(dir))) {
                event.setCancelled(true);
                return;
            }
        }
    }

    /**
     * Fires on piston retraction
     */
    @EventHandler(ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {

        // Check if piston is inside the protected area
        if (isProtected(event.getBlock())) {
            event.setCancelled(true);
            return;
        }

        BlockFace dir = event.getDirection();

        // Check every block pulled by the piston
        for (Block block : event.getBlocks()) {
            if (isProtected(block)  || isProtected(block.getRelative(dir))) {
                event.setCancelled(true);
                return;
            }
        }

    }

    //--------------------------------------------
    // EXPLOSIONS
    //--------------------------------------------

    /**
     * Fires when an entity explodes
     */
    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(this::isProtected);
    }

    /**
     * Fires when on block explodes
     */
    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(this::isProtected);
    }

    //--------------------------------------------
    // TREES, MUSHROOMS, FERTILIZATION & GROWTH
    //--------------------------------------------

    /**
     * Fires when structure grows
     */
    @EventHandler(ignoreCancelled = true)
    public void onStructureGrow(StructureGrowEvent event) {
        // Cancel if growth is in the protected area
        if (isProtected(event.getLocation())) {
            event.setCancelled(true);
            return;
        }

        // If growth occurs, trim any blocks in protected area
        event.getBlocks().removeIf(blockState -> isProtected(blockState.getBlock()));
    }

    /**
     * Fires when block grows, spreads or forms
     */
    @EventHandler(ignoreCancelled = true)
    public void onBlockGrow(BlockGrowEvent event) {
        if (isProtected(event.getBlock())) event.setCancelled(true);
    }

    /**
     * Fires when block is going to be fertilized
     */
    @EventHandler(ignoreCancelled = true)
    public void onBlockFertilize(BlockFertilizeEvent event) {
        if (isProtected(event.getBlock())) event.setCancelled(true);
    }

    //--------------------------------------------
    // REDSTONE
    //--------------------------------------------

    /**
     * Fires on redstone change
     */
    @EventHandler
    public void onRedstoneChange(BlockRedstoneEvent event) {
        if (isProtected(event.getBlock())) event.setNewCurrent(event.getOldCurrent());
    }

    //--------------------------------------------
    // PLAYER INTERACTIONS
    //--------------------------------------------

    /**
     * Fires when a player interacts with a block
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true) // HIGH for future block interactions in the future
    public void onBlockInteract(PlayerInteractEvent event) {

        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;

        if (event.getPlayer().getGameMode() == GameMode.CREATIVE) return;

        Block block = event.getClickedBlock();
        if (block == null || !isProtected(block)) return;

        BlockData data = block.getBlockData();

        if (data instanceof Openable || data instanceof Powerable)
            event.setUseInteractedBlock(Event.Result.DENY);

    }



}
