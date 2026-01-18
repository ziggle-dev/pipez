package me.doozyz.plugin.pipes.network;

import me.doozyz.plugin.pipes.util.BlockPos;
import me.doozyz.plugin.pipes.util.Direction;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

public class PipeNetwork {
    private final Map<BlockPos, PipeNode> nodes;
    private final Set<BlockPos> inputNodes;
    private final Set<BlockPos> outputNodes;
    private final Map<BlockPos, Integer> inputRoundRobinIndex;
    private long tickCount;

    public PipeNetwork() {
        this.nodes = new HashMap<>();
        this.inputNodes = new HashSet<>();
        this.outputNodes = new HashSet<>();
        this.inputRoundRobinIndex = new HashMap<>();
        this.tickCount = 0;
    }

    public void addNode(PipeNode node) {
        nodes.put(node.getPosition(), node);
        node.setNetwork(this);
    }


    public PipeNode getNode(BlockPos position) {
        return nodes.get(position);
    }

    public Collection<PipeNode> getNodes() {
        return nodes.values();
    }

    public int size() {
        return nodes.size();
    }

    public boolean isEmpty() {
        return nodes.isEmpty();
    }

    public void markAsInput(BlockPos position) {
        if (nodes.containsKey(position)) {
            inputNodes.add(position);
        }
    }

    public void markAsOutput(BlockPos position) {
        if (nodes.containsKey(position)) {
            outputNodes.add(position);
        }
    }

    public Set<BlockPos> getInputNodes() {
        return Collections.unmodifiableSet(inputNodes);
    }

    public Set<BlockPos> getOutputNodes() {
        return Collections.unmodifiableSet(outputNodes);
    }

    public void unmarkAsInput(BlockPos position) {
        inputNodes.remove(position);
        inputRoundRobinIndex.remove(position);
    }

    public void unmarkAsOutput(BlockPos position) {
        outputNodes.remove(position);
    }

    public long getTickCount() {
        return tickCount;
    }

    // BFS pathfinding through connected pipes
    public List<BlockPos> findPathToSpecificOutput(BlockPos start, BlockPos targetOutput) {
        if (!nodes.containsKey(start) || !outputNodes.contains(targetOutput)) {
            return Collections.emptyList();
        }

        Queue<BlockPos> queue = new LinkedList<>();
        Map<BlockPos, BlockPos> cameFrom = new HashMap<>();
        Set<BlockPos> visited = new HashSet<>();

        queue.add(start);
        visited.add(start);
        cameFrom.put(start, null);

        while (!queue.isEmpty()) {
            BlockPos current = queue.poll();

            if (current.equals(targetOutput)) {
                return reconstructPath(cameFrom, current);
            }

            PipeNode currentNode = nodes.get(current);
            if (currentNode == null) continue;

            for (Direction dir : currentNode.getConnections()) {
                BlockPos neighbor = current.offset(dir);

                if (!visited.contains(neighbor) && nodes.containsKey(neighbor)) {
                    visited.add(neighbor);
                    cameFrom.put(neighbor, current);
                    queue.add(neighbor);
                }
            }
        }

        return Collections.emptyList();
    }

    // each input node has its own round-robin state so all inputs can reach all outputs
    public List<BlockPos> findPathToNextOutputRoundRobin(BlockPos start) {
        if (!nodes.containsKey(start) || outputNodes.isEmpty()) {
            return Collections.emptyList();
        }

        // sorted list for consistent indexed access
        List<BlockPos> outputList = new ArrayList<>(outputNodes);
        outputList.sort((a, b) -> {
            int cmp = Integer.compare(a.getX(), b.getX());
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a.getY(), b.getY());
            if (cmp != 0) return cmp;
            return Integer.compare(a.getZ(), b.getZ());
        });
        int numOutputs = outputList.size();

        int lastIndex = inputRoundRobinIndex.getOrDefault(start, 0);

        for (int i = 0; i < numOutputs; i++) {
            int idx = (lastIndex + i) % numOutputs;
            BlockPos targetOutput = outputList.get(idx);

            // Allow same node to be both input and output (single pipe with INPUT and OUTPUT connections)
            if (targetOutput.equals(start)) {
                inputRoundRobinIndex.put(start, (idx + 1) % numOutputs);
                return Collections.singletonList(start);
            }

            List<BlockPos> path = findPathToSpecificOutput(start, targetOutput);
            if (!path.isEmpty()) {
                inputRoundRobinIndex.put(start, (idx + 1) % numOutputs);
                return path;
            }
        }

        return Collections.emptyList();
    }

    private List<BlockPos> reconstructPath(Map<BlockPos, BlockPos> cameFrom, BlockPos end) {
        List<BlockPos> path = new ArrayList<>();
        BlockPos current = end;

        while (current != null) {
            path.add(0, current);
            current = cameFrom.get(current);
        }

        return path;
    }

    public void merge(PipeNetwork other) {
        if (other == this) return;

        for (PipeNode node : other.nodes.values()) {
            this.addNode(node);
        }
        this.inputNodes.addAll(other.inputNodes);
        this.outputNodes.addAll(other.outputNodes);
        this.inputRoundRobinIndex.putAll(other.inputRoundRobinIndex);
    }

    // defensive copy prevents ConcurrentModificationException from ECS events on another thread
    public void tick() {
        tickCount++;
        List<PipeNode> nodeSnapshot = new ArrayList<>(nodes.values());
        for (PipeNode node : nodeSnapshot) {
            node.tick();
        }
    }
}
