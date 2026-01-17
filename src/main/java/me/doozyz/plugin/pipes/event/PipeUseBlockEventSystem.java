package me.doozyz.plugin.pipes.event;

import com.hypixel.hytale.component.Archetype;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Vector3i;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import me.doozyz.plugin.pipes.util.BlockPos;
import me.doozyz.plugin.pipes.util.PipeType;
import me.doozyz.plugin.pipes.PipesPlugin;
import me.doozyz.plugin.pipes.gui.PipeConfigGui;
import me.doozyz.plugin.pipes.network.PipeNetworkManager;
import me.doozyz.plugin.pipes.network.PipeNode;

import javax.annotation.Nonnull;
import java.util.UUID;

public class PipeUseBlockEventSystem extends EntityEventSystem<EntityStore, UseBlockEvent.Pre> {

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    public PipeUseBlockEventSystem() {
        super(UseBlockEvent.Pre.class);
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> archetypeChunk,
                       @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer,
                       @Nonnull UseBlockEvent.Pre event) {
        try {
            String blockTypeId = event.getBlockType().getId();

            PipeType pipeType = PipeType.fromBlockTypeId(blockTypeId);
            if (pipeType != null) {
                LOGGER.atInfo().log("UseBlockEvent on pipe: " + blockTypeId + ", InteractionType: " + event.getInteractionType());
            }

            if (event.getInteractionType() != InteractionType.Use) {
                return;
            }

            if (pipeType == null) {
                return;
            }

            LOGGER.atInfo().log("Processing Use interaction on pipe: " + blockTypeId);

            World world = commandBuffer.getExternalData().getWorld();
            UUID worldId = world.getWorldConfig().getUuid();
            Vector3i targetBlock = event.getTargetBlock();
            BlockPos position = BlockPos.fromVector3i(targetBlock);

            PipeNetworkManager networkManager = PipesPlugin.getInstance().getNetworkManager();
            networkManager.registerWorld(worldId, world);

            PipeNode node = networkManager.getPipeAt(worldId, position);
            if (node != null) {
                Ref<EntityStore> entityRef = archetypeChunk.getReferenceTo(index);

                Player playerComponent = store.getComponent(entityRef, Player.getComponentType());
                if (playerComponent == null) {
                    LOGGER.atWarning().log("Player component is null");
                    return;
                }

                PlayerRef playerRef = store.getComponent(entityRef, PlayerRef.getComponentType());
                if (playerRef == null) {
                    LOGGER.atWarning().log("PlayerRef is null");
                    return;
                }

                LOGGER.atInfo().log("Opening pipe config GUI for player: " + playerRef.getUuid());

                PipeConfigGui configGui = new PipeConfigGui(playerRef, worldId, position);
                playerComponent.getPageManager().openCustomPage(entityRef, store, configGui);

                event.setCancelled(true);
            }
        } catch (Exception e) {
            LOGGER.atSevere().withCause(e).log("Error handling pipe use event");
        }
    }

    @Override
    public Query<EntityStore> getQuery() {
        return Archetype.empty();
    }
}
