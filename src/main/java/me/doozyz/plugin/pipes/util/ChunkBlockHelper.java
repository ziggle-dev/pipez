package me.doozyz.plugin.pipes.util;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.meta.BlockState;
import com.hypixel.hytale.server.core.universe.world.meta.state.ItemContainerBlockState;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;

import javax.annotation.Nullable;

@SuppressWarnings("removal")
public final class ChunkBlockHelper {

    private static final int CHUNK_SIZE = 32;
    private static final int CHUNK_MASK = CHUNK_SIZE - 1;

    private ChunkBlockHelper() {}

    public static int toLocalX(int worldX) {
        return worldX & CHUNK_MASK;
    }

    public static int toLocalZ(int worldZ) {
        return worldZ & CHUNK_MASK;
    }

    public static int getChunkX(int worldX) {
        return worldX >> 5;
    }

    public static int getChunkZ(int worldZ) {
        return worldZ >> 5;
    }

    public static boolean isValidY(int y) {
        return y >= 0 && y <= 255;
    }

    // multi-block structures (furnaces) store state only at "master" block; fillers point to master
    @Nullable
    public static BlockState getBlockStateFollowingFiller(WorldChunk chunk, int x, int y, int z) {
        int localX = toLocalX(x);
        int localZ = toLocalZ(z);

        int filler = chunk.getFiller(localX, y, localZ);
        if (filler != 0) {
            int fillerX = FillerBlockUtil.unpackX(filler);
            int fillerY = FillerBlockUtil.unpackY(filler);
            int fillerZ = FillerBlockUtil.unpackZ(filler);
            int masterX = x - fillerX;
            int masterY = y - fillerY;
            int masterZ = z - fillerZ;

            int currentChunkX = chunk.getX();
            int currentChunkZ = chunk.getZ();
            int masterChunkX = getChunkX(masterX);
            int masterChunkZ = getChunkZ(masterZ);

            WorldChunk masterChunk;
            if (masterChunkX == currentChunkX && masterChunkZ == currentChunkZ) {
                masterChunk = chunk;
            } else {
                masterChunk = chunk.getWorld().getChunkIfLoaded(ChunkUtil.indexChunkFromBlock(masterX, masterZ));
                if (masterChunk == null) {
                    return null;
                }
            }

            return masterChunk.getState(toLocalX(masterX), masterY, toLocalZ(masterZ));
        }

        return chunk.getState(localX, y, localZ);
    }

    @Nullable
    public static ItemContainer getItemContainer(WorldChunk chunk, int x, int y, int z) {
        BlockState blockState = getBlockStateFollowingFiller(chunk, x, y, z);
        if (blockState instanceof ItemContainerBlockState containerState) {
            return containerState.getItemContainer();
        }
        return null;
    }

    public static boolean hasInventoryAt(World world, BlockPos pos) {
        WorldChunk chunk = world.getChunkIfLoaded(ChunkUtil.indexChunkFromBlock(pos.getX(), pos.getZ()));
        if (chunk == null) return false;

        BlockState blockState = getBlockStateFollowingFiller(chunk, pos.getX(), pos.getY(), pos.getZ());
        return blockState instanceof ItemContainerBlockState;
    }

    public static int getFiller(WorldChunk chunk, int x, int y, int z) {
        return chunk.getFiller(toLocalX(x), y, toLocalZ(z));
    }
}
