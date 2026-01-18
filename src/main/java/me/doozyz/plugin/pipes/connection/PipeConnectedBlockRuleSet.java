package me.doozyz.plugin.pipes.connection;

import com.hypixel.hytale.assetstore.map.BlockTypeAssetMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.math.vector.Vector3i;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.connectedblocks.ConnectedBlockRuleSet;
import com.hypixel.hytale.server.core.universe.world.connectedblocks.ConnectedBlocksUtil;
import me.doozyz.plugin.pipes.util.BlockPos;
import me.doozyz.plugin.pipes.util.ChunkBlockHelper;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Map;
import java.util.Optional;

public class PipeConnectedBlockRuleSet extends ConnectedBlockRuleSet {

    public static final BuilderCodec<PipeConnectedBlockRuleSet> CODEC = BuilderCodec
        .builder(PipeConnectedBlockRuleSet.class, PipeConnectedBlockRuleSet::new)
        .append(
            new KeyedCodec<>("BasePipeBlockId", Codec.STRING),
            (ruleSet, id) -> ruleSet.basePipeBlockId = id,
            ruleSet -> ruleSet.basePipeBlockId
        )
        .add()
        .build();

    private static final int NORTH = 1;
    private static final int EAST = 2;
    private static final int SOUTH = 4;
    private static final int WEST = 8;
    private static final int UP = 16;
    private static final int DOWN = 32;

    private static final Map<String, String> SHAPE_TO_SUFFIX = Map.of(
        "isolated", "_Isolated",
        "end", "_End",
        "straight", "_Straight",
        "corner", "_Corner",
        "t_junction", "_T",
        "cross", "_Cross"
    );

    private String basePipeBlockId;

    public PipeConnectedBlockRuleSet() {
    }

    @Override
    public boolean onlyUpdateOnPlacement() {
        return false;
    }

    @Override
    public Optional<ConnectedBlocksUtil.ConnectedBlockResult> getConnectedBlockType(
            @Nonnull World world,
            @Nonnull Vector3i coordinate,
            @Nonnull BlockType blockType,
            int rotation,
            @Nullable Vector3i placementNormal,
            boolean isPlacement) {

        int connectionMask = calculateConnectionMask(world, coordinate);
        String shapeName = getShapeFromMask(connectionMask);
        int targetRotation = calculateRotation(connectionMask, shapeName);

        String suffix = SHAPE_TO_SUFFIX.get(shapeName);
        if (suffix == null) {
            return Optional.empty();
        }

        String targetBlockId = basePipeBlockId + suffix;

        return Optional.of(new ConnectedBlocksUtil.ConnectedBlockResult(targetBlockId, targetRotation));
    }

    @Override
    public void updateCachedBlockTypes(@Nonnull BlockType blockType,
                                        @Nonnull BlockTypeAssetMap<String, BlockType> assetMap) {
    }

    @Override
    @Nullable
    public com.hypixel.hytale.protocol.ConnectedBlockRuleSet toPacket(
            @Nonnull BlockTypeAssetMap<String, BlockType> assetMap) {
        return null;
    }

    private int calculateConnectionMask(@Nonnull World world, @Nonnull Vector3i position) {
        int mask = 0;

        if (shouldConnectTo(world, position.getX(), position.getY(), position.getZ() - 1)) {
            mask |= NORTH;
        }

        if (shouldConnectTo(world, position.getX() + 1, position.getY(), position.getZ())) {
            mask |= EAST;
        }

        if (shouldConnectTo(world, position.getX(), position.getY(), position.getZ() + 1)) {
            mask |= SOUTH;
        }

        if (shouldConnectTo(world, position.getX() - 1, position.getY(), position.getZ())) {
            mask |= WEST;
        }

        if (shouldConnectTo(world, position.getX(), position.getY() + 1, position.getZ())) {
            mask |= UP;
        }

        if (shouldConnectTo(world, position.getX(), position.getY() - 1, position.getZ())) {
            mask |= DOWN;
        }

        return mask;
    }

    private boolean shouldConnectTo(@Nonnull World world, int x, int y, int z) {
        WorldChunk chunk = world.getChunkIfLoaded(ChunkUtil.indexChunkFromBlock(x, z));
        if (chunk == null) return false;

        int localX = x & 31;
        int localZ = z & 31;

        // Check if it's a pipe
        BlockType neighborType = chunk.getBlockType(localX, y, localZ);
        if (neighborType != null) {
            String blockId = neighborType.getId();
            if (blockId != null && blockId.contains("Pipe_Item")) {
                return true;
            }
        }

        BlockPos pos = new BlockPos(x, y, z);
        return ChunkBlockHelper.hasInventoryAt(world, pos);
    }

    private String getShapeFromMask(int mask) {
        int horizontalMask = mask & (NORTH | EAST | SOUTH | WEST);
        int verticalMask = mask & (UP | DOWN);
        int horizontalCount = Integer.bitCount(horizontalMask);
        int verticalCount = Integer.bitCount(verticalMask);
        int totalCount = horizontalCount + verticalCount;

        switch (totalCount) {
            case 0:
                return "isolated";
            case 1:
                return "end";
            case 2:
                // Check for straight (opposite directions)
                if (horizontalMask == (NORTH | SOUTH) || horizontalMask == (EAST | WEST)) {
                    return "straight";
                }
                // Vertical straight (up-down only)
                if (verticalMask == (UP | DOWN) && horizontalCount == 0) {
                    return "straight";
                }
                return "corner";
            case 3:
                return "t_junction";
            default:
                // 4, 5, or 6 connections - use cross (best visual fit)
                return "cross";
        }
    }

    // Rotation index calculation: roll * 16 + pitch * 4 + yaw
    // Rotation ordinals: None=0, Ninety=1, OneEighty=2, TwoSeventy=3
    // Vertical rotation uses pitch=90° (ordinal 1) -> base index 4
    private static final int PITCH_90 = 4;   // 0*16 + 1*4 + 0 = vertical pointing up
    private static final int PITCH_270 = 12; // 0*16 + 3*4 + 0 = vertical pointing down

    private int calculateRotation(int mask, String shape) {
        int horizontalMask = mask & (NORTH | EAST | SOUTH | WEST);
        int verticalMask = mask & (UP | DOWN);
        boolean hasUp = (verticalMask & UP) != 0;
        boolean hasDown = (verticalMask & DOWN) != 0;
        boolean isVerticalOnly = horizontalMask == 0 && verticalMask != 0;

        switch (shape) {
            case "isolated":
            case "cross":
                return 0;

            case "end":
                // Horizontal end rotations
                if ((horizontalMask & NORTH) != 0) return 0;
                if ((horizontalMask & EAST) != 0) return 3;
                if ((horizontalMask & SOUTH) != 0) return 2;
                if ((horizontalMask & WEST) != 0) return 1;
                // Vertical-only end: use pitch rotation
                if (hasUp) return PITCH_90;
                if (hasDown) return PITCH_270;
                return 0;

            case "straight":
                // Horizontal straight
                if ((horizontalMask & NORTH) != 0 && (horizontalMask & SOUTH) != 0) return 0;
                if ((horizontalMask & EAST) != 0 && (horizontalMask & WEST) != 0) return 1;
                // Vertical straight (up-down): use pitch rotation
                if (isVerticalOnly) return PITCH_90;
                return 0;

            case "corner":
                // Horizontal corner rotations
                if ((horizontalMask & NORTH) != 0 && (horizontalMask & EAST) != 0) return 0;
                if ((horizontalMask & EAST) != 0 && (horizontalMask & SOUTH) != 0) return 3;
                if ((horizontalMask & SOUTH) != 0 && (horizontalMask & WEST) != 0) return 2;
                if ((horizontalMask & WEST) != 0 && (horizontalMask & NORTH) != 0) return 1;
                // Vertical + horizontal corner: use pitch + yaw combination
                if (hasUp || hasDown) {
                    int pitchBase = hasUp ? PITCH_90 : PITCH_270;
                    if ((horizontalMask & NORTH) != 0) return pitchBase;
                    if ((horizontalMask & EAST) != 0) return pitchBase + 1;
                    if ((horizontalMask & SOUTH) != 0) return pitchBase + 2;
                    if ((horizontalMask & WEST) != 0) return pitchBase + 3;
                }
                return 0;

            case "t_junction":
                // For T-junction, find which horizontal direction is missing
                if ((horizontalMask & SOUTH) == 0 && Integer.bitCount(horizontalMask) >= 2) return 0;
                if ((horizontalMask & WEST) == 0 && Integer.bitCount(horizontalMask) >= 2) return 3;
                if ((horizontalMask & NORTH) == 0 && Integer.bitCount(horizontalMask) >= 2) return 2;
                if ((horizontalMask & EAST) == 0 && Integer.bitCount(horizontalMask) >= 2) return 1;
                // Mixed vertical+horizontal T-junctions: use pitch
                if (hasUp || hasDown) {
                    return hasUp ? PITCH_90 : PITCH_270;
                }
                return 0;

            default:
                return 0;
        }
    }
}
