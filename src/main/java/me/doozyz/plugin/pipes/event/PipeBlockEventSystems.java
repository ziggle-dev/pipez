package me.doozyz.plugin.pipes.event;

import com.hypixel.hytale.component.Archetype;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.math.vector.Vector3i;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import me.doozyz.plugin.pipes.util.BlockPos;
import me.doozyz.plugin.pipes.util.PipeType;
import me.doozyz.plugin.pipes.PipesPlugin;

import javax.annotation.Nonnull;
import java.util.UUID;

public final class PipeBlockEventSystems {

    private PipeBlockEventSystems() {
    }

    public static class PipePlaceBlockEventSystem extends EntityEventSystem<EntityStore, PlaceBlockEvent> {

        public PipePlaceBlockEventSystem() {
            super(PlaceBlockEvent.class);
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> archetypeChunk,
                           @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer,
                           @Nonnull PlaceBlockEvent event) {
            World world = commandBuffer.getExternalData().getWorld();

            UUID worldId = world.getWorldConfig().getUuid();
            PipesPlugin.getInstance().getNetworkManager().registerWorld(worldId, world);

            ItemStack itemInHand = event.getItemInHand();
            if (itemInHand == null) return;

            String blockKey = itemInHand.getBlockKey();
            PipeType pipeType = PipeType.fromBlockTypeId(blockKey);

            if (pipeType != null) {
                Vector3i targetBlock = event.getTargetBlock();
                BlockPos position = BlockPos.fromVector3i(targetBlock);

                PipesPlugin.getInstance().getNetworkManager().onPipePlaced(worldId, position, pipeType);
            }
        }

        @Override
        public Query<EntityStore> getQuery() {
            return Archetype.empty();
        }
    }

    public static class InventoryPlaceBlockEventSystem extends EntityEventSystem<EntityStore, PlaceBlockEvent> {

        public InventoryPlaceBlockEventSystem() {
            super(PlaceBlockEvent.class);
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> archetypeChunk,
                           @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer,
                           @Nonnull PlaceBlockEvent event) {
            World world = commandBuffer.getExternalData().getWorld();

            ItemStack itemInHand = event.getItemInHand();
            if (itemInHand == null) return;

            String blockKey = itemInHand.getBlockKey();
            if (PipeType.fromBlockTypeId(blockKey) != null) {
                return;
            }

            Vector3i targetBlock = event.getTargetBlock();
            BlockPos position = BlockPos.fromVector3i(targetBlock);

            UUID worldId = world.getWorldConfig().getUuid();
            PipesPlugin.getInstance().getNetworkManager().onPotentialInventoryPlaced(worldId, position);

            PipesPlugin.getInstance().getConnectionManager().registerWorld(worldId, world);
            PipesPlugin.getInstance().getConnectionManager().onInventoryChanged(worldId, position);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return Archetype.empty();
        }
    }

    public static class InventoryBreakBlockEventSystem extends EntityEventSystem<EntityStore, BreakBlockEvent> {

        public InventoryBreakBlockEventSystem() {
            super(BreakBlockEvent.class);
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> archetypeChunk,
                           @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer,
                           @Nonnull BreakBlockEvent event) {
            World world = commandBuffer.getExternalData().getWorld();
            if (world == null) return;

            BlockType blockType = event.getBlockType();
            String blockTypeId = blockType != null ? blockType.getId() : null;

            if (PipeType.fromBlockTypeId(blockTypeId) != null) {
                return;
            }

            Vector3i targetBlock = event.getTargetBlock();
            BlockPos position = BlockPos.fromVector3i(targetBlock);

            UUID worldId = world.getWorldConfig().getUuid();
            PipesPlugin.getInstance().getNetworkManager().onInventoryRemoved(worldId, position);

            PipesPlugin.getInstance().getConnectionManager().registerWorld(worldId, world);
            PipesPlugin.getInstance().getConnectionManager().onInventoryChanged(worldId, position);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return Archetype.empty();
        }
    }

    public static class PipeBreakBlockEventSystem extends EntityEventSystem<EntityStore, BreakBlockEvent> {

        public PipeBreakBlockEventSystem() {
            super(BreakBlockEvent.class);
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> archetypeChunk,
                           @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer,
                           @Nonnull BreakBlockEvent event) {
            World world = commandBuffer.getExternalData().getWorld();
            if (world == null) return;

            UUID worldId = world.getWorldConfig().getUuid();
            PipesPlugin.getInstance().getNetworkManager().registerWorld(worldId, world);

            BlockType blockType = event.getBlockType();
            String blockTypeId = blockType != null ? blockType.getId() : null;
            PipeType pipeType = PipeType.fromBlockTypeId(blockTypeId);

            if (pipeType != null) {
                Vector3i targetBlock = event.getTargetBlock();
                BlockPos position = BlockPos.fromVector3i(targetBlock);

                PipesPlugin.getInstance().getNetworkManager().onPipeRemoved(worldId, position);
            }
        }

        @Override
        public Query<EntityStore> getQuery() {
            return Archetype.empty();
        }
    }
}
