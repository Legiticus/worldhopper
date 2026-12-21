package dawnwalker.dev.worldhopper.utilities;

import java.util.UUID;

public class PlayerState {

    private final UUID uuid;
    private byte[] inventoryBytes;
    private int heldSlot;
    private int level;
    private float progress;
    private final long epoch;

    public PlayerState(UUID uuid, byte[] inventoryBytes, int heldSlot, int level, float progress, long epoch) {
        this.uuid = uuid;
        this.inventoryBytes = inventoryBytes;
        this.heldSlot = heldSlot;
        this.level = level;
        this.progress = progress;
        this.epoch = epoch;
    }

    public UUID getUuid() {
        return uuid;
    }

    public byte[] getInventoryBytes() {
        return inventoryBytes;
    }

    public void setInventoryBytes(byte[] inventoryBytes) {
        this.inventoryBytes = inventoryBytes;
    }

    public int getHeldSlot() {
        return heldSlot;
    }

    public void setHeldSlot(int heldSlot) {
        this.heldSlot = heldSlot;
    }

    public int getLevel() {
        return level;
    }

    public void setLevel(int level) {
        this.level = level;
    }

    public float getProgress() {
        return progress;
    }

    public void setProgress(float progress) {
        this.progress = progress;
    }

    public long getEpoch() {
        return epoch;
    }
}
