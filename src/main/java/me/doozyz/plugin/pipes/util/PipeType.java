package me.doozyz.plugin.pipes.util;

import javax.annotation.Nullable;

public enum PipeType {
    BASIC("Basic_Pipe_Item", 20, 1);

    private final String assetId;
    private final int ticksPerTransfer;
    private final int itemsPerTransfer;

    PipeType(String assetId, int ticksPerTransfer, int itemsPerTransfer) {
        this.assetId = assetId;
        this.ticksPerTransfer = ticksPerTransfer;
        this.itemsPerTransfer = itemsPerTransfer;
    }

    public String getBlockTypeId() {
        return assetId;
    }

    public String getItemTypeId() {
        return assetId;
    }

    public int getTicksPerTransfer() {
        return ticksPerTransfer;
    }

    public int getItemsPerTransfer() {
        return itemsPerTransfer;
    }

    // recognizes base IDs and variants (e.g., Basic_Pipe_Item_Isolated)
    @Nullable
    public static PipeType fromBlockTypeId(@Nullable String blockTypeId) {
        if (blockTypeId == null) return null;
        for (PipeType type : values()) {
            if (blockTypeId.equals(type.assetId) || blockTypeId.startsWith(type.assetId + "_")) {
                return type;
            }
        }
        return null;
    }

    @Nullable
    public static PipeType fromItemId(@Nullable String itemTypeId) {
        if (itemTypeId == null) return null;
        for (PipeType type : values()) {
            if (type.assetId.equals(itemTypeId)) {
                return type;
            }
        }
        return null;
    }
}
