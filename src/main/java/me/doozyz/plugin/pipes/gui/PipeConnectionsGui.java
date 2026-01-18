package me.doozyz.plugin.pipes.gui;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import me.doozyz.plugin.pipes.PipesPlugin;
import me.doozyz.plugin.pipes.network.PipeNetworkManager;
import me.doozyz.plugin.pipes.network.PipeNode;
import me.doozyz.plugin.pipes.network.PipeNode.ConnectionMode;
import me.doozyz.plugin.pipes.util.BlockPos;
import me.doozyz.plugin.pipes.util.ChunkBlockHelper;
import me.doozyz.plugin.pipes.util.Direction;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.UUID;

public class PipeConnectionsGui extends InteractiveCustomUIPage<PipeConnectionsGui.ConnectionEventData> {

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();


    private final UUID worldId;
    private final BlockPos pipePos;
    private final PlayerRef playerRef;

    public PipeConnectionsGui(@Nonnull PlayerRef playerRef, @Nonnull UUID worldId, @Nonnull BlockPos pipePos) {
        super(playerRef, CustomPageLifetime.CanDismiss, ConnectionEventData.CODEC);
        this.playerRef = playerRef;
        this.worldId = worldId;
        this.pipePos = pipePos;
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder commandBuilder,
                      @Nonnull UIEventBuilder eventBuilder, @Nonnull Store<EntityStore> store) {
        PipeNetworkManager networkManager = PipesPlugin.getInstance().getNetworkManager();
        PipeNode node = networkManager.getPipeAt(worldId, pipePos);

        if (node == null) {
            LOGGER.atWarning().log("Pipe not found at " + pipePos + " when building connections GUI");
            return;
        }

        commandBuilder.append("Pages/PipeConnectionsPage.ui");

        World world = networkManager.getWorld(worldId);

        for (Direction dir : Direction.values()) {
            String dirName = capitalize(dir.name());
            BlockPos neighborPos = pipePos.offset(dir);
            ConnectionMode mode = node.getConnectionMode(dir);

            // Set block icon on the ItemIcon
            String blockId = getBlockIdAt(world, neighborPos);
            if (blockId != null && !blockId.isEmpty()) {
                // Strip state definition suffixes (e.g., "*Furniture_Dungeon_Chest_Epic_State_Definitions_CloseWindow" -> "Furniture_Dungeon_Chest_Epic")
                String cleanedBlockId = stripStateDefinition(blockId);
                LOGGER.atInfo().log("Direction " + dir + " -> raw: " + blockId + " -> cleaned: " + cleanedBlockId);
                commandBuilder.set("#" + dirName + "Icon.ItemId", cleanedBlockId);
            }

            // Set border color based on mode
            String borderColor = switch (mode) {
                case INPUT -> "#2a7a3a";    // Green for input
                case OUTPUT -> "#c9a050";   // Gold/orange for output
                case IGNORED -> "#3a4a5a";  // Gray for ignored/off
            };

            commandBuilder.set("#" + dirName + "Border.Background", borderColor);

            // Add click event on the Button to cycle mode
            eventBuilder.addEventBinding(
                CustomUIEventBindingType.Activating,
                "#" + dirName + "Btn",
                new EventData().append("Action", "cycleMode").append("Direction", dir.name()),
                false
            );
        }

        // Back button
        eventBuilder.addEventBinding(
            CustomUIEventBindingType.Activating,
            "#BackButton",
            new EventData().append("Action", "back"),
            false
        );
    }

    @Nullable
    private String getBlockIdAt(World world, BlockPos pos) {
        if (world == null) {
            return null;
        }

        // Check if it's a pipe first
        PipeNetworkManager networkManager = PipesPlugin.getInstance().getNetworkManager();
        PipeNode neighborPipe = networkManager.getPipeAt(worldId, pos);
        if (neighborPipe != null) {
            return neighborPipe.getPipeType().getBlockTypeId();
        }

        // Get block from world
        WorldChunk chunk = world.getChunkIfLoaded(ChunkUtil.indexChunkFromBlock(pos.getX(), pos.getZ()));
        if (chunk == null) {
            return null;
        }

        int localX = ChunkBlockHelper.toLocalX(pos.getX());
        int localZ = ChunkBlockHelper.toLocalZ(pos.getZ());

        // Check for filler blocks (multi-block structures like furnaces)
        int filler = chunk.getFiller(localX, pos.getY(), localZ);
        if (filler != 0) {
            // Follow filler to master block
            int fillerX = com.hypixel.hytale.server.core.util.FillerBlockUtil.unpackX(filler);
            int fillerY = com.hypixel.hytale.server.core.util.FillerBlockUtil.unpackY(filler);
            int fillerZ = com.hypixel.hytale.server.core.util.FillerBlockUtil.unpackZ(filler);
            int masterX = pos.getX() - fillerX;
            int masterY = pos.getY() - fillerY;
            int masterZ = pos.getZ() - fillerZ;

            WorldChunk masterChunk = world.getChunkIfLoaded(ChunkUtil.indexChunkFromBlock(masterX, masterZ));
            if (masterChunk != null) {
                var masterBlockType = masterChunk.getBlockType(
                    ChunkBlockHelper.toLocalX(masterX), masterY, ChunkBlockHelper.toLocalZ(masterZ));
                if (masterBlockType != null) {
                    String blockId = masterBlockType.getId();
                    if (blockId != null && !blockId.toLowerCase().contains("air")) {
                        return blockId;
                    }
                }
            }
        }

        // Regular block
        var blockType = chunk.getBlockType(localX, pos.getY(), localZ);
        if (blockType != null) {
            String blockId = blockType.getId();
            if (blockId != null && !blockId.toLowerCase().contains("air")) {
                return blockId;
            }
        }

        return null;
    }

    private String stripStateDefinition(String blockId) {
        if (blockId == null) return null;

        // Remove ALL leading asterisks
        while (blockId.startsWith("*")) {
            blockId = blockId.substring(1);
        }

        // Remove state definition suffix (e.g., "_State_Definitions_CloseWindow")
        int stateIndex = blockId.indexOf("_State_Definitions_");
        if (stateIndex > 0) {
            blockId = blockId.substring(0, stateIndex);
        }

        return blockId;
    }

    private String capitalize(String str) {
        if (str == null || str.isEmpty()) return str;
        return str.charAt(0) + str.substring(1).toLowerCase();
    }

    private String formatBlockName(String blockId) {
        if (blockId == null || blockId.isEmpty()) return "Empty";
        // Remove namespace prefix if present (e.g., "hytale:stone" -> "stone")
        int colonIndex = blockId.indexOf(':');
        String name = colonIndex >= 0 ? blockId.substring(colonIndex + 1) : blockId;
        // Replace underscores with spaces and capitalize words
        String[] words = name.split("_");
        StringBuilder result = new StringBuilder();
        for (String word : words) {
            if (!word.isEmpty()) {
                if (result.length() > 0) result.append(" ");
                result.append(Character.toUpperCase(word.charAt(0)));
                if (word.length() > 1) result.append(word.substring(1).toLowerCase());
            }
        }
        return result.length() > 0 ? result.toString() : "Block";
    }

    private ConnectionMode getNextMode(ConnectionMode current) {
        return switch (current) {
            case INPUT -> ConnectionMode.OUTPUT;
            case OUTPUT -> ConnectionMode.IGNORED;
            case IGNORED -> ConnectionMode.INPUT;
        };
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
                                @Nonnull ConnectionEventData data) {
        PipeNetworkManager networkManager = PipesPlugin.getInstance().getNetworkManager();
        PipeNode node = networkManager.getPipeAt(worldId, pipePos);

        if (node == null) {
            LOGGER.atWarning().log("Pipe not found when handling connection event at " + pipePos);
            close();
            return;
        }

        String action = data.action;

        switch (action) {
            case "cycleMode" -> {
                Direction dir = Direction.valueOf(data.direction);
                ConnectionMode currentMode = node.getConnectionMode(dir);
                ConnectionMode newMode = getNextMode(currentMode);
                networkManager.setConnectionMode(worldId, pipePos, dir, newMode);
                rebuild();
            }
            case "back" -> {
                // Close this page and open the main config page
                Player playerComponent = store.getComponent(ref, Player.getComponentType());
                if (playerComponent != null) {
                    PipeConfigGui configGui = new PipeConfigGui(playerRef, worldId, pipePos);
                    playerComponent.getPageManager().openCustomPage(ref, store, configGui);
                } else {
                    close();
                }
            }
        }
    }

    public static class ConnectionEventData {
        public static final BuilderCodec<ConnectionEventData> CODEC = BuilderCodec.builder(ConnectionEventData.class, ConnectionEventData::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (e, v) -> e.action = v, e -> e.action)
            .add()
            .append(new KeyedCodec<>("Direction", Codec.STRING), (e, v) -> e.direction = v != null ? v : "", e -> e.direction)
            .add()
            .build();

        public String action = "";
        public String direction = "";
    }
}
