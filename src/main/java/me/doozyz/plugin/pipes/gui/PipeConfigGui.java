package me.doozyz.plugin.pipes.gui;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import me.doozyz.plugin.pipes.PipesPlugin;
import me.doozyz.plugin.pipes.network.PipeNetworkManager;
import me.doozyz.plugin.pipes.network.PipeNode;
import me.doozyz.plugin.pipes.util.BlockPos;

import javax.annotation.Nonnull;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class PipeConfigGui extends InteractiveCustomUIPage<PipeConfigGui.PipeEventData> {

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    private static final Value<String> MODE_BUTTON_STYLE = Value.ref("Common.ui", "SecondaryTextButtonStyle");
    private static final Value<String> MODE_BUTTON_SELECTED_STYLE = Value.ref("Common.ui", "DefaultTextButtonStyle");

    private static final Map<UUID, PipeGuiSession> activeSessions = new ConcurrentHashMap<>();

    public record PipeGuiSession(UUID worldId, BlockPos pipePos) {}

    private final UUID worldId;
    private final BlockPos pipePos;
    private final PlayerRef playerRef;

    public PipeConfigGui(@Nonnull PlayerRef playerRef, @Nonnull UUID worldId, @Nonnull BlockPos pipePos) {
        super(playerRef, CustomPageLifetime.CanDismiss, PipeEventData.CODEC);
        this.playerRef = playerRef;
        this.worldId = worldId;
        this.pipePos = pipePos;

        activeSessions.put(playerRef.getUuid(), new PipeGuiSession(worldId, pipePos));
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder commandBuilder,
                      @Nonnull UIEventBuilder eventBuilder, @Nonnull Store<EntityStore> store) {
        PipeNetworkManager networkManager = PipesPlugin.getInstance().getNetworkManager();
        PipeNode node = networkManager.getPipeAt(worldId, pipePos);

        if (node == null) {
            LOGGER.atWarning().log("Pipe not found at " + pipePos + " when building GUI");
            return;
        }

        commandBuilder.append("Pages/PipeConfigPage.ui");

        commandBuilder.set("#PositionLabel.Text", "Position: " + pipePos.getX() + ", " + pipePos.getY() + ", " + pipePos.getZ());
        commandBuilder.set("#TypeLabel.Text", "Type: " + node.getPipeType().name());

        boolean hasNetwork = node.getNetwork() != null;
        commandBuilder.set("#NetworkLabel.Text", "Network: " + (hasNetwork ? "Connected" : "Isolated"));

        commandBuilder.set("#PriorityValue.Text", String.valueOf(node.getPriority()));

        boolean isInput = node.getMode() == PipeNode.PipeMode.INPUT;
        if (isInput) {
            commandBuilder.set("#InputModeButton.Style", MODE_BUTTON_SELECTED_STYLE);
            commandBuilder.set("#OutputModeButton.Style", MODE_BUTTON_STYLE);
        } else {
            commandBuilder.set("#InputModeButton.Style", MODE_BUTTON_STYLE);
            commandBuilder.set("#OutputModeButton.Style", MODE_BUTTON_SELECTED_STYLE);
        }

        commandBuilder.set("#NetworkStatsSection.Visible", hasNetwork);
        if (hasNetwork) {
            commandBuilder.set("#PipeCountLabel.Text", "Pipes in network: " + node.getNetwork().size());
            commandBuilder.set("#InputCountLabel.Text", "Input nodes: " + node.getNetwork().getInputNodes().size());
            commandBuilder.set("#OutputCountLabel.Text", "Output nodes: " + node.getNetwork().getOutputNodes().size());
        }

        eventBuilder.addEventBinding(
            CustomUIEventBindingType.Activating,
            "#InputModeButton",
            new EventData().append("Action", "mode").append("Value", "INPUT"),
            false
        );

        eventBuilder.addEventBinding(
            CustomUIEventBindingType.Activating,
            "#OutputModeButton",
            new EventData().append("Action", "mode").append("Value", "OUTPUT"),
            false
        );

        eventBuilder.addEventBinding(
            CustomUIEventBindingType.Activating,
            "#PriorityUpButton",
            new EventData().append("Action", "priority").append("Value", "up"),
            false
        );

        eventBuilder.addEventBinding(
            CustomUIEventBindingType.Activating,
            "#PriorityDownButton",
            new EventData().append("Action", "priority").append("Value", "down"),
            false
        );

        eventBuilder.addEventBinding(
            CustomUIEventBindingType.Activating,
            "#CloseButton",
            new EventData().append("Action", "close"),
            false
        );
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
                                @Nonnull PipeEventData data) {
        PipeNetworkManager networkManager = PipesPlugin.getInstance().getNetworkManager();
        PipeNode node = networkManager.getPipeAt(worldId, pipePos);

        if (node == null) {
            LOGGER.atWarning().log("Pipe not found when handling event at " + pipePos);
            close();
            return;
        }

        String action = data.action;
        String value = data.value;

        switch (action) {
            case "mode" -> {
                PipeNode.PipeMode newMode = PipeNode.PipeMode.valueOf(value);
                networkManager.setPipeMode(worldId, pipePos, newMode);
                rebuild();
            }
            case "priority" -> {
                int currentPriority = node.getPriority();
                int newPriority = "up".equals(value)
                    ? Math.min(currentPriority + 1, 10)
                    : Math.max(currentPriority - 1, 0);
                networkManager.setPipePriority(worldId, pipePos, newPriority);
                rebuild();
            }
            case "close" -> close();
        }
    }

    @Override
    public void onDismiss(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        activeSessions.remove(playerRef.getUuid());
        super.onDismiss(ref, store);
    }

    public static PipeGuiSession getSession(UUID playerId) {
        return activeSessions.get(playerId);
    }

    public static class PipeEventData {
        public static final BuilderCodec<PipeEventData> CODEC = BuilderCodec.builder(PipeEventData.class, PipeEventData::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (e, v) -> e.action = v, e -> e.action)
            .add()
            .append(new KeyedCodec<>("Value", Codec.STRING), (e, v) -> e.value = v != null ? v : "", e -> e.value)
            .add()
            .build();

        public String action = "";
        public String value = "";
    }
}
