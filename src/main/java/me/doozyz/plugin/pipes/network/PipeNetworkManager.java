package me.doozyz.plugin.pipes.network;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.meta.BlockState;
import com.hypixel.hytale.server.core.universe.world.meta.state.ItemContainerBlockState;
import me.doozyz.plugin.pipes.util.BlockPos;
import me.doozyz.plugin.pipes.util.Direction;
import me.doozyz.plugin.pipes.util.PipeType;
import me.doozyz.plugin.pipes.util.ChunkBlockHelper;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class PipeNetworkManager {

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    private static final String SAVE_FILE_NAME = "pipe_networks.dat";
    private static final int SAVE_FORMAT_VERSION = 2;
    private static final long AUTO_SAVE_INTERVAL = 1200;
    private static final int RETRY_INTERVAL = 20;
    private static final int MAX_RETRIES = 10;

    private final Map<UUID, Map<BlockPos, PipeNode>> worldPipes = new ConcurrentHashMap<>();
    private final Map<UUID, Set<PipeNetwork>> worldNetworks = new ConcurrentHashMap<>();
    private final Map<BlockPos, ItemContainer> connectedInventories = new ConcurrentHashMap<>();
    private final Map<UUID, World> worldReferences = new ConcurrentHashMap<>();
    private final Set<PipeRetryEntry> pipesNeedingRetry = ConcurrentHashMap.newKeySet();

    private long tickCount = 0;
    private boolean dirty = false;

    private record PipeRetryEntry(UUID worldId, BlockPos pipePos, BlockPos inventoryPos, Direction direction, int retryCount) {
        PipeRetryEntry withIncrementedRetry() {
            return new PipeRetryEntry(worldId, pipePos, inventoryPos, direction, retryCount + 1);
        }
    }

    public PipeNetworkManager() {
    }

    public void registerWorld(UUID worldId, World world) {
        boolean isNewWorld = !worldReferences.containsKey(worldId);
        worldReferences.put(worldId, world);

        if (isNewWorld && worldPipes.containsKey(worldId)) {
            LOGGER.atInfo().log("World registered with " + worldPipes.get(worldId).size() + " pre-loaded pipes");
            rescanInventoryConnections(worldId);
        }
    }

    public void onPipePlaced(UUID worldId, BlockPos position, PipeType pipeType) {
        dirty = true;

        PipeNode newNode = new PipeNode(worldId, position, pipeType);
        newNode.setMode(PipeNode.PipeMode.OUTPUT);

        worldPipes.computeIfAbsent(worldId, k -> new ConcurrentHashMap<>()).put(position, newNode);

        Set<PipeNetwork> adjacentNetworks = new HashSet<>();
        List<Direction> inventoryDirections = new ArrayList<>();

        for (Direction dir : Direction.values()) {
            BlockPos neighborPos = position.offset(dir);
            PipeNode neighbor = getPipeAt(worldId, neighborPos);

            if (neighbor != null) {
                newNode.addConnection(dir);
                neighbor.addConnection(dir.getOpposite());
                if (neighbor.getNetwork() != null) {
                    adjacentNetworks.add(neighbor.getNetwork());
                }
            }

            World world = worldReferences.get(worldId);
            if (world != null && ChunkBlockHelper.hasInventoryAt(world, neighborPos)) {
                inventoryDirections.add(dir);
            }
        }

        joinOrCreateNetwork(worldId, newNode, adjacentNetworks);

        for (Direction dir : inventoryDirections) {
            checkInventoryConnection(worldId, newNode, position.offset(dir), dir);
        }

        LOGGER.atFine().log("Pipe placed at " + position);
    }

    // expanded radius handles multi-block structures (furnaces) where filler blocks differ from master block
    public void onPotentialInventoryPlaced(UUID worldId, BlockPos inventoryPos) {
        Map<BlockPos, PipeNode> pipes = worldPipes.get(worldId);
        if (pipes == null || pipes.isEmpty()) return;

        final int SEARCH_RADIUS = 3;

        for (PipeNode pipe : pipes.values()) {
            BlockPos pipePos = pipe.getPosition();

            // Check if pipe is within search radius
            int dx = Math.abs(pipePos.getX() - inventoryPos.getX());
            int dy = Math.abs(pipePos.getY() - inventoryPos.getY());
            int dz = Math.abs(pipePos.getZ() - inventoryPos.getZ());

            if (dx <= SEARCH_RADIUS && dy <= SEARCH_RADIUS && dz <= SEARCH_RADIUS) {
                for (Direction dir : Direction.values()) {
                    BlockPos neighborPos = pipePos.offset(dir);
                    if (getPipeAt(worldId, neighborPos) != null) continue;

                    pipesNeedingRetry.add(new PipeRetryEntry(worldId, pipePos, neighborPos, dir, 0));
                }
                LOGGER.atFine().log("Queued inventory rescan for pipe at " + pipePos + " due to block placed at " + inventoryPos);
            }
        }
    }

    public void onInventoryRemoved(UUID worldId, BlockPos removedPos) {
        Map<BlockPos, PipeNode> pipes = worldPipes.get(worldId);
        if (pipes == null || pipes.isEmpty()) return;

        final int SEARCH_RADIUS = 3;

        Set<BlockPos> inventoriesToRemove = new HashSet<>();
        for (BlockPos invPos : connectedInventories.keySet()) {
            int dx = Math.abs(invPos.getX() - removedPos.getX());
            int dy = Math.abs(invPos.getY() - removedPos.getY());
            int dz = Math.abs(invPos.getZ() - removedPos.getZ());

            if (dx <= SEARCH_RADIUS && dy <= SEARCH_RADIUS && dz <= SEARCH_RADIUS) {
                inventoriesToRemove.add(invPos);
            }
        }

        if (inventoriesToRemove.isEmpty()) {
            return;
        }

        LOGGER.atInfo().log("Checking " + inventoriesToRemove.size() + " inventories near removed block at " + removedPos);

        World world = worldReferences.get(worldId);

        for (BlockPos invPos : inventoriesToRemove) {
            boolean stillValid = false;

            if (world != null) {
                stillValid = ChunkBlockHelper.hasInventoryAt(world, invPos);
            }

            if (!stillValid) {
                connectedInventories.remove(invPos);
                LOGGER.atFine().log("Removed stale inventory entry at " + invPos);

                for (Direction dir : Direction.values()) {
                    BlockPos neighborPos = invPos.offset(dir);
                    PipeNode adjacentPipe = pipes.get(neighborPos);

                    if (adjacentPipe != null) {
                        Direction pipeToInventoryDir = dir.getOpposite();
                        adjacentPipe.removeConnection(pipeToInventoryDir);

                        PipeNetwork network = adjacentPipe.getNetwork();
                        if (network != null) {
                            network.unmarkAsInput(adjacentPipe.getPosition());
                            network.unmarkAsOutput(adjacentPipe.getPosition());
                        }

                        LOGGER.atFine().log("Removed inventory connection from pipe at " + neighborPos);
                    }
                }
            }
        }
    }

    public void onPipeRemoved(UUID worldId, BlockPos position) {
        dirty = true;

        Map<BlockPos, PipeNode> pipes = worldPipes.get(worldId);
        if (pipes == null) return;

        PipeNode removedNode = pipes.remove(position);
        if (removedNode == null) return;

        for (Direction dir : removedNode.getConnections()) {
            PipeNode neighbor = pipes.get(position.offset(dir));
            if (neighbor != null) {
                neighbor.removeConnection(dir.getOpposite());
            }
        }

        PipeNetwork oldNetwork = removedNode.getNetwork();
        if (oldNetwork != null) {
            rebuildNetworksAfterRemoval(worldId, oldNetwork, position);
        }

        connectedInventories.remove(position);
        LOGGER.atFine().log("Pipe removed at " + position);
    }

    public PipeNode.PipeMode togglePipeMode(UUID worldId, BlockPos position) {
        PipeNode node = getPipeAt(worldId, position);
        if (node == null) return null;

        dirty = true;
        PipeNode.PipeMode newMode = node.getMode() == PipeNode.PipeMode.INPUT
            ? PipeNode.PipeMode.OUTPUT
            : PipeNode.PipeMode.INPUT;

        node.setMode(newMode);

        PipeNetwork network = node.getNetwork();
        if (network != null) {
            if (newMode == PipeNode.PipeMode.INPUT) {
                network.unmarkAsOutput(position);
                network.markAsInput(position);
            } else {
                network.unmarkAsInput(position);
                network.markAsOutput(position);
            }
        }

        LOGGER.atInfo().log("Pipe mode changed to " + newMode + " at " + position);
        return newMode;
    }

    public PipeNode.PipeMode setPipeMode(UUID worldId, BlockPos position, PipeNode.PipeMode mode) {
        PipeNode node = getPipeAt(worldId, position);
        if (node == null) return null;

        if (node.getMode() == mode) return mode;

        dirty = true;
        node.setMode(mode);

        PipeNetwork network = node.getNetwork();
        if (network != null) {
            if (mode == PipeNode.PipeMode.INPUT) {
                network.unmarkAsOutput(position);
                network.markAsInput(position);
            } else {
                network.unmarkAsInput(position);
                network.markAsOutput(position);
            }
        }

        LOGGER.atInfo().log("Pipe mode set to " + mode + " at " + position);
        return mode;
    }

    public boolean setPipePriority(UUID worldId, BlockPos position, int priority) {
        PipeNode node = getPipeAt(worldId, position);
        if (node == null) return false;

        priority = Math.max(0, Math.min(10, priority));

        if (node.getPriority() == priority) return true;

        dirty = true;
        node.setPriority(priority);
        LOGGER.atFine().log("Pipe priority set to " + priority + " at " + position);
        return true;
    }

    public PipeNode getPipeAt(UUID worldId, BlockPos position) {
        Map<BlockPos, PipeNode> pipes = worldPipes.get(worldId);
        return pipes != null ? pipes.get(position) : null;
    }

    public void onChunkLoaded(UUID worldId, WorldChunk chunk) {
        Map<BlockPos, PipeNode> pipes = worldPipes.get(worldId);
        if (pipes == null || pipes.isEmpty()) return;

        int chunkX = chunk.getX();
        int chunkZ = chunk.getZ();

        processRetriesForChunk(worldId, chunkX, chunkZ);

        for (PipeNode node : pipes.values()) {
            BlockPos pos = node.getPosition();
            int pipeChunkX = ChunkBlockHelper.getChunkX(pos.getX());
            int pipeChunkZ = ChunkBlockHelper.getChunkZ(pos.getZ());

            // also process pipes in adjacent chunks that might have neighbors in this chunk
            boolean pipeInThisChunk = (pipeChunkX == chunkX && pipeChunkZ == chunkZ);
            boolean pipeInAdjacentChunk = Math.abs(pipeChunkX - chunkX) <= 1 && Math.abs(pipeChunkZ - chunkZ) <= 1;

            if (!pipeInThisChunk && !pipeInAdjacentChunk) {
                continue;
            }

            for (Direction dir : Direction.values()) {
                BlockPos neighborPos = pos.offset(dir);
                if (getPipeAt(worldId, neighborPos) != null) continue;

                int neighborChunkX = ChunkBlockHelper.getChunkX(neighborPos.getX());
                int neighborChunkZ = ChunkBlockHelper.getChunkZ(neighborPos.getZ());

                if (neighborChunkX == chunkX && neighborChunkZ == chunkZ) {
                    checkInventoryConnectionWithChunk(worldId, node, neighborPos, dir, chunk);
                }
            }
        }
    }

    private void processRetriesForChunk(UUID worldId, int chunkX, int chunkZ) {
        if (pipesNeedingRetry.isEmpty()) return;

        Set<PipeRetryEntry> toProcess = new HashSet<>();
        for (PipeRetryEntry entry : pipesNeedingRetry) {
            if (!entry.worldId().equals(worldId)) continue;

            int invChunkX = ChunkBlockHelper.getChunkX(entry.inventoryPos().getX());
            int invChunkZ = ChunkBlockHelper.getChunkZ(entry.inventoryPos().getZ());

            if (invChunkX == chunkX && invChunkZ == chunkZ) {
                toProcess.add(entry);
            }
        }

        for (PipeRetryEntry entry : toProcess) {
            pipesNeedingRetry.remove(entry);

            PipeNode node = getPipeAt(entry.worldId(), entry.pipePos());
            if (node == null || connectedInventories.containsKey(entry.inventoryPos())) {
                continue;
            }

            if (tryInventoryConnectionRetry(entry.worldId(), node, entry.inventoryPos(), entry.direction())) {
                LOGGER.atFine().log("Chunk load triggered successful inventory detection at " + entry.inventoryPos());
            } else {
                pipesNeedingRetry.add(entry.withIncrementedRetry());
            }
        }
    }

    public void tick() {
        tickCount++;

        if (dirty && tickCount % AUTO_SAVE_INTERVAL == 0) {
            saveNetworks();
        }

        if (tickCount % RETRY_INTERVAL == 0 && !pipesNeedingRetry.isEmpty()) {
            processInventoryConnectionRetries();
        }

        Map<UUID, Set<PipeNetwork>> networkSnapshot = new HashMap<>();
        for (var entry : worldNetworks.entrySet()) {
            networkSnapshot.put(entry.getKey(), new HashSet<>(entry.getValue()));
        }

        for (var entry : networkSnapshot.entrySet()) {
            for (PipeNetwork network : entry.getValue()) {
                tickNetwork(entry.getKey(), network);
            }
        }
    }

    public String getStats() {
        int totalPipes = worldPipes.values().stream().mapToInt(Map::size).sum();
        int totalNetworks = worldNetworks.values().stream().mapToInt(Set::size).sum();
        return "Pipes: " + totalPipes + ", Networks: " + totalNetworks + ", Inventories: " + connectedInventories.size();
    }

    private void joinOrCreateNetwork(UUID worldId, PipeNode newNode, Set<PipeNetwork> adjacentNetworks) {
        if (adjacentNetworks.isEmpty()) {
            PipeNetwork newNetwork = new PipeNetwork();
            newNetwork.addNode(newNode);
            worldNetworks.computeIfAbsent(worldId, k -> new HashSet<>()).add(newNetwork);
        } else if (adjacentNetworks.size() == 1) {
            adjacentNetworks.iterator().next().addNode(newNode);
        } else {
            Iterator<PipeNetwork> iterator = adjacentNetworks.iterator();
            PipeNetwork primaryNetwork = iterator.next();
            primaryNetwork.addNode(newNode);

            Set<PipeNetwork> networks = worldNetworks.get(worldId);
            while (iterator.hasNext()) {
                PipeNetwork networkToMerge = iterator.next();
                primaryNetwork.merge(networkToMerge);
                networks.remove(networkToMerge);
            }
        }
    }

    private void rebuildNetworksAfterRemoval(UUID worldId, PipeNetwork oldNetwork, BlockPos removedPos) {
        Set<PipeNetwork> networks = worldNetworks.get(worldId);
        if (networks == null) return;

        networks.remove(oldNetwork);

        Set<BlockPos> remainingPositions = new HashSet<>();
        for (PipeNode node : oldNetwork.getNodes()) {
            if (!node.getPosition().equals(removedPos)) {
                remainingPositions.add(node.getPosition());
                node.setNetwork(null);
            }
        }

        while (!remainingPositions.isEmpty()) {
            BlockPos start = remainingPositions.iterator().next();
            PipeNetwork newNetwork = new PipeNetwork();
            List<PipeNode> nodesInNewNetwork = new ArrayList<>();

            Queue<BlockPos> queue = new LinkedList<>();
            queue.add(start);

            while (!queue.isEmpty()) {
                BlockPos current = queue.poll();
                if (!remainingPositions.remove(current)) continue;

                PipeNode node = getPipeAt(worldId, current);
                if (node != null) {
                    newNetwork.addNode(node);
                    nodesInNewNetwork.add(node);
                    for (Direction dir : node.getConnections()) {
                        BlockPos neighbor = current.offset(dir);
                        if (remainingPositions.contains(neighbor)) {
                            queue.add(neighbor);
                        }
                    }
                }
            }

            // Restore input/output markers for nodes with inventory connections
            for (PipeNode node : nodesInNewNetwork) {
                if (hasInventoryConnection(worldId, node)) {
                    if (node.getMode() == PipeNode.PipeMode.INPUT) {
                        newNetwork.markAsInput(node.getPosition());
                    } else {
                        newNetwork.markAsOutput(node.getPosition());
                    }
                }
            }

            if (!newNetwork.isEmpty()) {
                networks.add(newNetwork);
            }
        }
    }

    private boolean hasInventoryConnection(UUID worldId, PipeNode node) {
        for (Direction dir : node.getConnections()) {
            BlockPos neighborPos = node.getPosition().offset(dir);
            if (getPipeAt(worldId, neighborPos) == null) {
                if (connectedInventories.containsKey(neighborPos)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void checkInventoryConnection(UUID worldId, PipeNode node, BlockPos neighborPos, Direction direction) {
        World world = worldReferences.get(worldId);
        if (world == null) return;

        WorldChunk chunk = world.getChunkIfLoaded(ChunkUtil.indexChunkFromBlock(neighborPos.getX(), neighborPos.getZ()));
        if (chunk == null) {
            pipesNeedingRetry.add(new PipeRetryEntry(worldId, node.getPosition(), neighborPos, direction, 0));
            return;
        }

        checkInventoryConnectionWithChunk(worldId, node, neighborPos, direction, chunk);
    }

    private void checkInventoryConnectionWithChunk(UUID worldId, PipeNode node, BlockPos neighborPos, Direction direction, WorldChunk chunk) {
        int y = neighborPos.getY();
        if (!ChunkBlockHelper.isValidY(y)) return;

        try {
            int filler = ChunkBlockHelper.getFiller(chunk, neighborPos.getX(), y, neighborPos.getZ());
            BlockState blockState = ChunkBlockHelper.getBlockStateFollowingFiller(chunk, neighborPos.getX(), y, neighborPos.getZ());

            if (blockState instanceof ItemContainerBlockState containerState) {
                ItemContainer container = containerState.getItemContainer();
                if (container == null) {
                    pipesNeedingRetry.add(new PipeRetryEntry(worldId, node.getPosition(), neighborPos, direction, 0));
                    return;
                }
                registerInventoryConnection(node, neighborPos, direction, container);
            } else if (blockState == null && filler != 0) {
                pipesNeedingRetry.add(new PipeRetryEntry(worldId, node.getPosition(), neighborPos, direction, 0));
            }
        } catch (ArrayIndexOutOfBoundsException e) {
            pipesNeedingRetry.add(new PipeRetryEntry(worldId, node.getPosition(), neighborPos, direction, 0));
        }
    }

    private void registerInventoryConnection(PipeNode node, BlockPos inventoryPos, Direction direction, ItemContainer container) {
        connectedInventories.put(inventoryPos, container);
        node.addConnection(direction);

        PipeNetwork network = node.getNetwork();
        if (network != null) {
            if (node.getMode() == PipeNode.PipeMode.INPUT) {
                network.markAsInput(node.getPosition());
            } else {
                network.markAsOutput(node.getPosition());
            }
        }
    }

    private void processInventoryConnectionRetries() {
        Set<PipeRetryEntry> snapshot = new HashSet<>(pipesNeedingRetry);

        for (PipeRetryEntry entry : snapshot) {
            pipesNeedingRetry.remove(entry);

            PipeNode node = getPipeAt(entry.worldId(), entry.pipePos());
            if (node == null || connectedInventories.containsKey(entry.inventoryPos())) {
                continue;
            }

            if (tryInventoryConnectionRetry(entry.worldId(), node, entry.inventoryPos(), entry.direction())) {
                LOGGER.atFine().log("Retry successful for inventory at " + entry.inventoryPos());
            } else if (entry.retryCount() >= MAX_RETRIES) {
                LOGGER.atFine().log("No inventory found at " + entry.inventoryPos());
            } else {
                pipesNeedingRetry.add(entry.withIncrementedRetry());
            }
        }
    }

    private boolean tryInventoryConnectionRetry(UUID worldId, PipeNode node, BlockPos neighborPos, Direction direction) {
        World world = worldReferences.get(worldId);
        if (world == null) return false;

        WorldChunk chunk = world.getChunkIfLoaded(ChunkUtil.indexChunkFromBlock(neighborPos.getX(), neighborPos.getZ()));
        if (chunk == null) return false;

        int y = neighborPos.getY();
        if (!ChunkBlockHelper.isValidY(y)) return false;

        try {
            BlockState blockState = ChunkBlockHelper.getBlockStateFollowingFiller(chunk, neighborPos.getX(), y, neighborPos.getZ());
            if (blockState instanceof ItemContainerBlockState containerState) {
                ItemContainer container = containerState.getItemContainer();
                if (container != null) {
                    registerInventoryConnection(node, neighborPos, direction, container);
                    return true;
                }
            }
        } catch (Exception e) {
        }
        return false;
    }

    private void rescanInventoryConnections(UUID worldId) {
        Map<BlockPos, PipeNode> pipes = worldPipes.get(worldId);
        if (pipes == null || pipes.isEmpty()) return;

        for (PipeNode node : pipes.values()) {
            for (Direction dir : Direction.values()) {
                BlockPos neighborPos = node.getPosition().offset(dir);
                if (getPipeAt(worldId, neighborPos) == null) {
                    checkInventoryConnection(worldId, node, neighborPos, dir);
                }
            }
        }
    }

    private void tickNetwork(UUID worldId, PipeNetwork network) {
        network.tick();

        Set<BlockPos> inputNodes = new HashSet<>(network.getInputNodes());
        for (BlockPos inputPos : inputNodes) {
            PipeNode inputNode = network.getNode(inputPos);
            if (inputNode != null && inputNode.canTransfer()) {
                processItemTransfer(network, inputNode);
            }
        }
    }

    private void processItemTransfer(PipeNetwork network, PipeNode sourceNode) {
        sourceNode.onTransfer();

        List<BlockPos> path = network.findPathToNextOutputRoundRobin(sourceNode.getPosition());
        if (path.isEmpty()) return;

        PipeNode destNode = network.getNode(path.get(path.size() - 1));
        if (destNode == null) return;

        ItemContainer sourceContainer = findAdjacentInventory(sourceNode);
        ItemContainer destContainer = findAdjacentInventory(destNode);

        if (sourceContainer != null && destContainer != null) {
            transferItems(sourceContainer, destContainer, sourceNode.getPipeType().getItemsPerTransfer());
        }
    }

    private ItemContainer findAdjacentInventory(PipeNode node) {
        World world = worldReferences.get(node.getWorldId());
        if (world == null) return null;

        for (Direction dir : Direction.values()) {
            BlockPos adjacent = node.getPosition().offset(dir);
            WorldChunk chunk = world.getChunkIfLoaded(ChunkUtil.indexChunkFromBlock(adjacent.getX(), adjacent.getZ()));
            if (chunk == null) continue;

            ItemContainer container = ChunkBlockHelper.getItemContainer(chunk, adjacent.getX(), adjacent.getY(), adjacent.getZ());
            if (container != null) {
                connectedInventories.put(adjacent, container);
                return container;
            }
        }
        return null;
    }

    private int transferItems(ItemContainer source, ItemContainer dest, int maxItemsPerSlot) {
        int transferred = 0;
        short startSlot = 0;
        short endSlot = source.getCapacity();

        if (source instanceof CombinedItemContainer combined && combined.getContainersSize() > 1) {
            ItemContainer outputContainer = combined.getContainer(combined.getContainersSize() - 1);
            startSlot = (short) (source.getCapacity() - outputContainer.getCapacity());
        }

        for (short slot = startSlot; slot < endSlot; slot++) {
            ItemStack stack = source.getItemStack(slot);
            if (stack == null || stack.isEmpty()) continue;

            int countToTransfer = Math.min(stack.getQuantity(), maxItemsPerSlot);
            ItemStack toTransfer = stack.withQuantity(countToTransfer);
            if (toTransfer == null) continue;

            var addResult = dest.addItemStack(toTransfer);
            if (addResult.succeeded()) {
                ItemStack remainder = addResult.getRemainder();
                int actuallyAdded = countToTransfer;
                if (remainder != null && !remainder.isEmpty()) {
                    actuallyAdded = countToTransfer - remainder.getQuantity();
                }

                if (actuallyAdded > 0) {
                    int remaining = stack.getQuantity() - actuallyAdded;
                    if (remaining <= 0) {
                        source.removeItemStackFromSlot(slot);
                    } else {
                        source.removeItemStackFromSlot(slot, actuallyAdded);
                    }
                    transferred += actuallyAdded;
                }
            }
        }
        return transferred;
    }

    private Path getSaveFilePath() {
        return Path.of("plugins", "pipes").toAbsolutePath().resolve(SAVE_FILE_NAME);
    }

    public synchronized void saveNetworks() {
        Path saveFile = getSaveFilePath();

        Map<UUID, List<PipeNode>> pipeSnapshot = new HashMap<>();
        int totalPipes = 0;
        for (var worldEntry : worldPipes.entrySet()) {
            List<PipeNode> nodes = new ArrayList<>(worldEntry.getValue().values());
            pipeSnapshot.put(worldEntry.getKey(), nodes);
            totalPipes += nodes.size();
        }

        try {
            Files.createDirectories(saveFile.getParent());

            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(saveFile)))) {
                out.writeInt(SAVE_FORMAT_VERSION);
                out.writeInt(totalPipes);

                for (var worldEntry : pipeSnapshot.entrySet()) {
                    UUID worldId = worldEntry.getKey();
                    for (PipeNode node : worldEntry.getValue()) {
                        out.writeLong(worldId.getMostSignificantBits());
                        out.writeLong(worldId.getLeastSignificantBits());
                        out.writeInt(node.getPosition().getX());
                        out.writeInt(node.getPosition().getY());
                        out.writeInt(node.getPosition().getZ());
                        out.writeUTF(node.getPipeType().name());
                        out.writeUTF(node.getMode().name());
                        out.writeInt(node.getPriority()); // v2: priority
                    }
                }
            }

            LOGGER.atInfo().log("Saved " + totalPipes + " pipes");
            dirty = false;
        } catch (IOException e) {
            LOGGER.atWarning().withCause(e).log("Failed to save pipe networks");
        }
    }

    public void loadNetworks() {
        Path saveFile = getSaveFilePath();
        if (!Files.exists(saveFile)) {
            LOGGER.atInfo().log("No saved pipe networks found");
            return;
        }

        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(saveFile)))) {
            int version = in.readInt();
            if (version > SAVE_FORMAT_VERSION) {
                LOGGER.atWarning().log("Save file version " + version + " is newer than supported");
            }

            int pipeCount = in.readInt();
            if (pipeCount < 0 || pipeCount > 1000000) {
                LOGGER.atWarning().log("Invalid pipe count: " + pipeCount);
                return;
            }

            List<LoadedPipeData> loadedPipes = new ArrayList<>(pipeCount);
            for (int i = 0; i < pipeCount; i++) {
                try {
                    UUID worldId = new UUID(in.readLong(), in.readLong());
                    BlockPos position = new BlockPos(in.readInt(), in.readInt(), in.readInt());
                    PipeType pipeType = PipeType.valueOf(in.readUTF());
                    PipeNode.PipeMode mode = PipeNode.PipeMode.valueOf(in.readUTF());
                    int priority = (version >= 2) ? in.readInt() : 0; // v2: priority
                    loadedPipes.add(new LoadedPipeData(worldId, position, pipeType, mode, priority));
                } catch (IllegalArgumentException e) {
                    LOGGER.atWarning().log("Skipping invalid pipe " + i);
                }
            }

            if (!loadedPipes.isEmpty()) {
                rebuildNetworksFromLoadedData(loadedPipes);
                LOGGER.atInfo().log("Loaded " + loadedPipes.size() + " pipes");
            }
        } catch (IOException e) {
            LOGGER.atWarning().withCause(e).log("Failed to load pipe networks");
        }
    }

    private record LoadedPipeData(UUID worldId, BlockPos position, PipeType pipeType, PipeNode.PipeMode mode, int priority) {}

    private void rebuildNetworksFromLoadedData(List<LoadedPipeData> loadedPipes) {
        for (LoadedPipeData data : loadedPipes) {
            PipeNode node = new PipeNode(data.worldId, data.position, data.pipeType);
            node.setMode(data.mode);
            node.setPriority(data.priority);
            worldPipes.computeIfAbsent(data.worldId, k -> new ConcurrentHashMap<>()).put(data.position, node);
        }

        for (LoadedPipeData data : loadedPipes) {
            PipeNode node = getPipeAt(data.worldId, data.position);
            if (node == null) continue;

            Set<PipeNetwork> adjacentNetworks = new HashSet<>();
            for (Direction dir : Direction.values()) {
                PipeNode neighbor = getPipeAt(data.worldId, data.position.offset(dir));
                if (neighbor != null) {
                    node.addConnection(dir);
                    neighbor.addConnection(dir.getOpposite());
                    if (neighbor.getNetwork() != null) {
                        adjacentNetworks.add(neighbor.getNetwork());
                    }
                }
            }

            if (node.getNetwork() == null) {
                joinOrCreateNetwork(data.worldId, node, adjacentNetworks);
            }
        }

        LOGGER.atInfo().log("Rebuilt " + worldNetworks.values().stream().mapToInt(Set::size).sum() + " networks");
    }
}
