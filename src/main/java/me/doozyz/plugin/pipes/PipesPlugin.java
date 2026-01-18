package me.doozyz.plugin.pipes;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.world.events.ChunkPreLoadProcessEvent;
import com.hypixel.hytale.server.core.universe.world.events.StartWorldEvent;
import com.hypixel.hytale.server.core.universe.world.connectedblocks.ConnectedBlockRuleSet;
import me.doozyz.plugin.pipes.command.PipeCommand;
import me.doozyz.plugin.pipes.connection.PipeConnectedBlockRuleSet;
import me.doozyz.plugin.pipes.connection.PipeConnectionManager;
import me.doozyz.plugin.pipes.event.PipeBlockEventSystems;
import me.doozyz.plugin.pipes.event.PipeUseBlockEventSystem;
import me.doozyz.plugin.pipes.network.PipeNetworkManager;

import javax.annotation.Nonnull;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class PipesPlugin extends JavaPlugin {

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    private static PipesPlugin instance;
    private PipeNetworkManager networkManager;
    private PipeConnectionManager connectionManager;
    private ScheduledExecutorService tickExecutor;

    public PipesPlugin(@Nonnull JavaPluginInit init) {
        super(init);
        instance = this;
        LOGGER.atInfo().log("Pipes Plugin v" + this.getManifest().getVersion().toString() + " initializing...");
    }

    @Override
    protected void setup() {
        LOGGER.atInfo().log("Setting up Pipes Plugin...");

        ConnectedBlockRuleSet.CODEC.register("Pipe", PipeConnectedBlockRuleSet.class, PipeConnectedBlockRuleSet.CODEC);
        LOGGER.atInfo().log("Registered Pipe ConnectedBlockRuleSet type");

        networkManager = new PipeNetworkManager();

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (networkManager != null) {
                LOGGER.atInfo().log("JVM shutdown hook triggered - saving pipe networks...");
                networkManager.saveNetworks();
            }
        }, "PipesPlugin-ShutdownHook"));

        networkManager.loadNetworks();

        connectionManager = new PipeConnectionManager();

        this.getEntityStoreRegistry().registerSystem(new PipeBlockEventSystems.PipePlaceBlockEventSystem());
        this.getEntityStoreRegistry().registerSystem(new PipeBlockEventSystems.PipeBreakBlockEventSystem());
        this.getEntityStoreRegistry().registerSystem(new PipeBlockEventSystems.InventoryPlaceBlockEventSystem());
        this.getEntityStoreRegistry().registerSystem(new PipeBlockEventSystems.InventoryBreakBlockEventSystem());

        this.getEntityStoreRegistry().registerSystem(new PipeUseBlockEventSystem());

        this.getCommandRegistry().registerCommand(new PipeCommand(this));

        this.getEventRegistry().registerGlobal(StartWorldEvent.class, this::onWorldStart);

        // pipes may be loaded from disk before their chunks are loaded
        this.getEventRegistry().registerGlobal(ChunkPreLoadProcessEvent.class, this::onChunkLoaded);

        // 50ms = 20 ticks per second
        tickExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "PipesPlugin-TickThread");
            t.setDaemon(true);
            return t;
        });
        tickExecutor.scheduleAtFixedRate(this::onTick, 50, 50, TimeUnit.MILLISECONDS);

        LOGGER.atInfo().log("Pipes Plugin setup complete!");
    }

    private void onWorldStart(StartWorldEvent event) {
        var world = event.getWorld();
        var worldId = world.getWorldConfig().getUuid();
        LOGGER.atInfo().log("World started: " + worldId + " - registering for pipe network");
        networkManager.registerWorld(worldId, world);
        connectionManager.registerWorld(worldId, world);
    }

    private void onChunkLoaded(ChunkPreLoadProcessEvent event) {
        var chunk = event.getChunk();
        var world = chunk.getWorld();
        var worldId = world.getWorldConfig().getUuid();

        networkManager.registerWorld(worldId, world);
        networkManager.onChunkLoaded(worldId, chunk);
    }

    private void onTick() {
        try {
            networkManager.tick();
        } catch (Exception e) {
            LOGGER.atWarning().withCause(e).log("Error during pipe network tick");
        }
    }

    @Override
    protected void shutdown() {
        LOGGER.atInfo().log("Disabling Pipes Plugin...");

        if (tickExecutor != null && !tickExecutor.isShutdown()) {
            tickExecutor.shutdown();
            try {
                if (!tickExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                    tickExecutor.shutdownNow();
                }
            } catch (InterruptedException e) {
                tickExecutor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }

        if (networkManager != null) {
            networkManager.saveNetworks();
        }

        LOGGER.atInfo().log("Pipes Plugin disabled.");
        super.shutdown();
    }

    public static PipesPlugin getInstance() {
        return instance;
    }

    public PipeNetworkManager getNetworkManager() {
        return networkManager;
    }

    public PipeConnectionManager getConnectionManager() {
        return connectionManager;
    }
}
