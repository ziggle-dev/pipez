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
        int connectionCount = Integer.bitCount(mask);
        switch (connectionCount) {
            case 0:
                return "isolated";
            case 1:
                return "end";
            case 2:
                if (mask == (NORTH | SOUTH) || mask == (EAST | WEST)) {
                    return "straight";
                }
                return "corner";
            case 3:
                return "t_junction";
            case 4:
                return "cross";
            default:
                return "isolated";
        }
    }

    private int calculateRotation(int mask, String shape) {
        switch (shape) {
            case "isolated":
            case "cross":
                return 0;

            case "end":
                if ((mask & NORTH) != 0) return 0;
                if ((mask & EAST) != 0) return 3;
                if ((mask & SOUTH) != 0) return 2;
                if ((mask & WEST) != 0) return 1;
                return 0;

            case "straight":
                if ((mask & NORTH) != 0 && (mask & SOUTH) != 0) return 0;
                if ((mask & EAST) != 0 && (mask & WEST) != 0) return 1;
                return 0;

            case "corner":
                if ((mask & NORTH) != 0 && (mask & EAST) != 0) return 0;
                if ((mask & EAST) != 0 && (mask & SOUTH) != 0) return 3;
                if ((mask & SOUTH) != 0 && (mask & WEST) != 0) return 2;
                if ((mask & WEST) != 0 && (mask & NORTH) != 0) return 1;
                return 0;

            case "t_junction":
                if ((mask & SOUTH) == 0) return 0;
                if ((mask & WEST) == 0) return 3;
                if ((mask & NORTH) == 0) return 2;
                if ((mask & EAST) == 0) return 1;
                return 0;

            default:
                return 0;
        }
    }
}
