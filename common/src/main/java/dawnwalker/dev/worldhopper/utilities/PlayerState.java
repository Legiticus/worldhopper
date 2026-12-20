package dawnwalker.dev.worldhopper.utilities;

import java.util.UUID;

public class PlayerState {

    private final UUID uuid;
    private final byte[] inventoryBytes;
    private final int heldSlot;
    private final int level;
    private final float progress;

    public PlayerState(UUID uuid, byte[] inventoryBytes, int heldSlot, int level, float progress) {
        this.uuid = uuid;
        this.inventoryBytes = inventoryBytes;
        this.heldSlot = heldSlot;
        this.level = level;
        this.progress = progress;
    }


    public UUID getUuid() {
        return uuid;
    }

    public byte[] getInventoryBytes() {
        return inventoryBytes;
    }

    public int getHeldSlot() {
        return heldSlot;
    }

    public int getLevel() {
        return level;
    }

    public float getProgress() {
        return progress;
    }
}
