package me.doozyz.plugin.pipes.network;

import me.doozyz.plugin.pipes.util.BlockPos;
import me.doozyz.plugin.pipes.util.Direction;
import me.doozyz.plugin.pipes.util.PipeType;

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

public class PipeNode {

    public enum PipeMode {
        INPUT,
        OUTPUT
    }

    private final UUID worldId;
    private final BlockPos position;
    private final PipeType pipeType;
    private final Set<Direction> connections;
    private PipeNetwork network;
    private int ticksSinceLastTransfer;
    private PipeMode mode;
    private int priority;

    public PipeNode(UUID worldId, BlockPos position, PipeType pipeType) {
        this.worldId = worldId;
        this.position = position;
        this.pipeType = pipeType;
        this.connections = EnumSet.noneOf(Direction.class);
        this.ticksSinceLastTransfer = 0;
        this.mode = PipeMode.OUTPUT;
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
    }

    public boolean hasConnection(Direction direction) {
        return connections.contains(direction);
    }

    public PipeNetwork getNetwork() {
        return network;
    }

    public void setNetwork(PipeNetwork network) {
        this.network = network;
    }

    public PipeMode getMode() {
        return mode;
    }

    public void setMode(PipeMode mode) {
        this.mode = mode;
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
