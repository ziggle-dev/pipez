package me.doozyz.plugin.pipes.connection;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import me.doozyz.plugin.pipes.util.BlockPos;
import me.doozyz.plugin.pipes.util.ChunkBlockHelper;
import me.doozyz.plugin.pipes.util.PipeType;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class PipeConnectionManager {

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    public static final int NORTH = 1;
    public static final int EAST = 2;
    public static final int SOUTH = 4;
    public static final int WEST = 8;

    public enum ConnectionShape {
        ISOLATED("isolated"),
        END("end"),
        STRAIGHT("straight"),
        CORNER("corner"),
        T_JUNCTION("t_junction"),
        CROSS("cross");

        private final String stateName;

        ConnectionShape(String stateName) {
            this.stateName = stateName;
        }

        public String getStateName() {
            return stateName;
        }

        public static ConnectionShape fromMask(int mask) {
            int connectionCount = Integer.bitCount(mask);
            switch (connectionCount) {
                case 0:
                    return ISOLATED;
                case 1:
                    return END;
                case 2:
                    if (mask == (NORTH | SOUTH) || mask == (EAST | WEST)) {
                        return STRAIGHT;
                    }
                    return CORNER;
                case 3:
                    return T_JUNCTION;
                case 4:
                    return CROSS;
                default:
                    return ISOLATED;
            }
        }
    }

    private final Map<UUID, World> worldReferences = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler;

    public PipeConnectionManager() {
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "PipeConnectionManager-Scheduler");
            t.setDaemon(true);
            return t;
        });
    }

    public void registerWorld(UUID worldId, World world) {
        worldReferences.put(worldId, world);
    }

    // two-phase update: fast (1ms) for immediate feedback, repair (50ms) after Hytale propagation
    public void onPipePlaced(@Nonnull UUID worldId, @Nonnull BlockPos position, @Nonnull PipeType pipeType) {
        scheduleUpdate(worldId, position, 1);

        World world = worldReferences.get(worldId);
        if (world != null) {
            scheduleNeighborUpdates(worldId, world, position, 1);

            scheduleUpdate(worldId, position, 50);
            scheduleNearbyPipeUpdates(worldId, world, position, 3, 50);
        }
    }

    private void scheduleNeighborUpdates(@Nonnull UUID worldId, @Nonnull World world,
                                          @Nonnull BlockPos center, long delayMs) {
        BlockPos[] neighbors = {
            center.offset(0, 0, -1),  // North
            center.offset(1, 0, 0),   // East
            center.offset(0, 0, 1),   // South
            center.offset(-1, 0, 0)   // West
        };
        for (BlockPos neighborPos : neighbors) {
            if (isPipeAt(world, neighborPos)) {
                scheduleUpdate(worldId, neighborPos, delayMs);
            }
        }
    }

    private void scheduleNearbyPipeUpdates(@Nonnull UUID worldId, @Nonnull World world,
                                            @Nonnull BlockPos center, int radius, long delayMs) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx == 0 && dz == 0) continue;
                BlockPos checkPos = center.offset(dx, 0, dz);
                if (isPipeAt(world, checkPos)) {
                    scheduleUpdate(worldId, checkPos, delayMs);
                }
            }
        }
    }

    private void scheduleUpdate(@Nonnull UUID worldId, @Nonnull BlockPos position, long delayMs) {
        scheduler.schedule(() -> {
            updatePipeConnectionsInternal(worldId, position);
        }, delayMs, TimeUnit.MILLISECONDS);
    }

    public void onPipeRemoved(@Nonnull UUID worldId, @Nonnull BlockPos position) {
        World world = worldReferences.get(worldId);
        if (world != null) {
            scheduleNeighborUpdates(worldId, world, position, 1);
            scheduleNeighborUpdates(worldId, world, position, 50);
        }
    }

    public void onInventoryChanged(@Nonnull UUID worldId, @Nonnull BlockPos inventoryPos) {
        World world = worldReferences.get(worldId);
        if (world == null) return;

        scheduleNearbyPipeUpdates(worldId, world, inventoryPos, 3, 1);
        scheduleNearbyPipeUpdates(worldId, world, inventoryPos, 3, 50);
    }

    private void updatePipeConnectionsInternal(@Nonnull UUID worldId, @Nonnull BlockPos position) {
        World world = worldReferences.get(worldId);
        if (world == null) {
            LOGGER.atWarning().log("World not found for connection update: " + worldId);
            return;
        }

        int connectionMask = calculateConnectionMask(world, position);
        ConnectionShape connectionShape = ConnectionShape.fromMask(connectionMask);
        int rotation = calculateRotation(connectionMask, connectionShape);

        updateBlockState(world, position, connectionShape, rotation);
    }

    private int calculateConnectionMask(@Nonnull World world, @Nonnull BlockPos position) {
        int mask = 0;

        BlockPos north = position.offset(0, 0, -1);
        if (isPipeAt(world, north) || ChunkBlockHelper.hasInventoryAt(world, north)) {
            mask |= NORTH;
        }

        BlockPos east = position.offset(1, 0, 0);
        if (isPipeAt(world, east) || ChunkBlockHelper.hasInventoryAt(world, east)) {
            mask |= EAST;
        }

        BlockPos south = position.offset(0, 0, 1);
        if (isPipeAt(world, south) || ChunkBlockHelper.hasInventoryAt(world, south)) {
            mask |= SOUTH;
        }

        BlockPos west = position.offset(-1, 0, 0);
        if (isPipeAt(world, west) || ChunkBlockHelper.hasInventoryAt(world, west)) {
            mask |= WEST;
        }

        return mask;
    }

    // rotation indices: 0=North, 1=West(90°CCW), 2=South(180°), 3=East(270°CCW)
    private int calculateRotation(int mask, ConnectionShape shape) {
        switch (shape) {
            case ISOLATED:
            case CROSS:
                return 0;

            case END:
                if ((mask & NORTH) != 0) return 0;
                if ((mask & EAST) != 0) return 3;
                if ((mask & SOUTH) != 0) return 2;
                if ((mask & WEST) != 0) return 1;
                return 0;

            case STRAIGHT:
                if ((mask & NORTH) != 0 && (mask & SOUTH) != 0) return 0;
                if ((mask & EAST) != 0 && (mask & WEST) != 0) return 1;
                return 0;

            case CORNER:
                if ((mask & NORTH) != 0 && (mask & EAST) != 0) return 0;
                if ((mask & EAST) != 0 && (mask & SOUTH) != 0) return 3;
                if ((mask & SOUTH) != 0 && (mask & WEST) != 0) return 2;
                if ((mask & WEST) != 0 && (mask & NORTH) != 0) return 1;
                return 0;

            case T_JUNCTION:
                if ((mask & SOUTH) == 0) return 0;
                if ((mask & WEST) == 0) return 3;
                if ((mask & NORTH) == 0) return 2;
                if ((mask & EAST) == 0) return 1;
                return 0;

            default:
                return 0;
        }
    }

    private boolean isPipeAt(@Nullable World world, @Nonnull BlockPos position) {
        if (world == null) return false;

        WorldChunk chunk = world.getChunkIfLoaded(
            ChunkUtil.indexChunkFromBlock(position.getX(), position.getZ())
        );
        if (chunk == null) return false;

        int localX = position.getX() & 31;
        int localZ = position.getZ() & 31;

        BlockType blockType = chunk.getBlockType(localX, position.getY(), localZ);
        if (blockType == null) return false;

        String blockId = blockType.getId();
        return blockId != null && (
            blockId.contains("Pipe_Item") ||
            PipeType.fromBlockTypeId(blockId) != null
        );
    }

    private static final Map<String, String> SHAPE_TO_SUFFIX = Map.of(
        "isolated", "_Isolated",
        "end", "_End",
        "straight", "_Straight",
        "corner", "_Corner",
        "t_junction", "_T",
        "cross", "_Cross"
    );

    private void updateBlockState(@Nonnull World world, @Nonnull BlockPos position,
                                  @Nonnull ConnectionShape connectionShape, int rotation) {
        WorldChunk chunk = world.getChunkIfLoaded(
            ChunkUtil.indexChunkFromBlock(position.getX(), position.getZ())
        );
        if (chunk == null) return;

        int localX = position.getX() & 31;
        int localZ = position.getZ() & 31;
        int y = position.getY();

        BlockType currentBlockType = chunk.getBlockType(localX, y, localZ);
        if (currentBlockType == null) return;

        String currentId = currentBlockType.getId();
        String baseId = getBaseBlockId(currentId);
        if (baseId == null) return;

        String shapeSuffix = SHAPE_TO_SUFFIX.get(connectionShape.getStateName());
        if (shapeSuffix == null) {
            LOGGER.atWarning().log("Unknown connection shape: " + connectionShape);
            return;
        }

        String targetBlockId = baseId + shapeSuffix;

        BlockType stateBlock = BlockType.getAssetMap().getAsset(targetBlockId);
        if (stateBlock == null) {
            LOGGER.atWarning().log("Block type not found: " + targetBlockId);
            return;
        }

        int blockId = BlockType.getAssetMap().getIndex(targetBlockId);
        int currentRotation = chunk.getRotationIndex(localX, y, localZ);

        if (!targetBlockId.equals(currentId) || currentRotation != rotation) {
            // 0x4 skips particles, 0x80 skips height updates
            int settings = 0x84;
            chunk.setBlock(position.getX(), y, position.getZ(), blockId, stateBlock, rotation, 0, settings);
        }
    }

    @Nullable
    private String getBaseBlockId(@Nonnull String blockId) {
        String[] variantSuffixes = {"_Isolated", "_End", "_Straight", "_Corner", "_T", "_Cross"};
        for (String suffix : variantSuffixes) {
            if (blockId.endsWith(suffix)) {
                return blockId.substring(0, blockId.length() - suffix.length());
            }
        }
        BlockType check = BlockType.getAssetMap().getAsset(blockId + "_Isolated");
        if (check != null) {
            return blockId;
        }
        return null;
    }

}
