package me.doozyz.plugin.pipes.network;

import me.doozyz.plugin.pipes.util.BlockPos;
import me.doozyz.plugin.pipes.util.Direction;
import me.doozyz.plugin.pipes.util.PipeType;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class PipeNode {

    public enum ConnectionMode {
        INPUT,
        OUTPUT,
        IGNORED
    }

    private final UUID worldId;
    private final BlockPos position;
    private final PipeType pipeType;
    private final Set<Direction> connections;
    private final Map<Direction, ConnectionMode> connectionModes;
    private PipeNetwork network;
    private int ticksSinceLastTransfer;
    private int priority;

    public PipeNode(UUID worldId, BlockPos position, PipeType pipeType) {
        this.worldId = worldId;
        this.position = position;
        this.pipeType = pipeType;
        this.connections = EnumSet.noneOf(Direction.class);
        this.connectionModes = new EnumMap<>(Direction.class);
        this.ticksSinceLastTransfer = 0;
        this.priority = 0;
    }

    public UUID getWorldId() {
        return worldId;
    }

    public BlockPos getPosition() {
        return position;
    }

    public PipeType getPipeType() {
        return pipeType;
    }

    public Set<Direction> getConnections() {
        return connections;
    }

    public void addConnection(Direction direction) {
        connections.add(direction);
    }

    public void removeConnection(Direction direction) {
        connections.remove(direction);
        // Don't remove connectionMode - it tracks user preference, not physical connection
    }

    public boolean hasConnection(Direction direction) {
        return connections.contains(direction);
    }

    public ConnectionMode getConnectionMode(Direction direction) {
        return connectionModes.getOrDefault(direction, ConnectionMode.OUTPUT);
    }

    public void setConnectionMode(Direction direction, ConnectionMode mode) {
        if (mode == ConnectionMode.IGNORED) {
            connectionModes.put(direction, mode);
        } else {
            connectionModes.put(direction, mode);
        }
    }

    public Map<Direction, ConnectionMode> getConnectionModes() {
        return connectionModes;
    }

    public boolean isConnectionIgnored(Direction direction) {
        return connectionModes.get(direction) == ConnectionMode.IGNORED;
    }

    public boolean isConnectionInput(Direction direction) {
        return connectionModes.getOrDefault(direction, ConnectionMode.OUTPUT) == ConnectionMode.INPUT;
    }

    public boolean isConnectionOutput(Direction direction) {
        return connectionModes.getOrDefault(direction, ConnectionMode.OUTPUT) == ConnectionMode.OUTPUT;
    }

    public boolean hasAnyInputConnection() {
        return connectionModes.values().stream().anyMatch(mode -> mode == ConnectionMode.INPUT);
    }

    public boolean hasAnyOutputConnection() {
        // Check for explicit OUTPUT modes
        if (connectionModes.values().stream().anyMatch(mode -> mode == ConnectionMode.OUTPUT)) {
            return true;
        }
        // Connections without explicit modes default to OUTPUT
        for (Direction dir : connections) {
            if (!connectionModes.containsKey(dir)) {
                return true;
            }
        }
        return false;
    }

    public PipeNetwork getNetwork() {
        return network;
    }

    public void setNetwork(PipeNetwork network) {
        this.network = network;
    }

    public int getPriority() {
        return priority;
    }

    public void setPriority(int priority) {
        this.priority = priority;
    }

    public boolean canTransfer() {
        return ticksSinceLastTransfer >= pipeType.getTicksPerTransfer();
    }

    public void tick() {
        ticksSinceLastTransfer++;
    }

    public void onTransfer() {
        ticksSinceLastTransfer = 0;
    }

    public BlockPos[] getConnectedNeighbors() {
        return connections.stream()
            .map(position::offset)
            .toArray(BlockPos[]::new);
    }

    @Override
    public String toString() {
        return "PipeNode{" +
            "pos=" + position +
            ", type=" + pipeType +
            ", connections=" + connections.size() +
            '}';
    }
}
