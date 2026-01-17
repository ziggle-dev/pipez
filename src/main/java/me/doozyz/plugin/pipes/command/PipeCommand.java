package me.doozyz.plugin.pipes.command;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.DefaultArg;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.transaction.ItemStackTransaction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import me.doozyz.plugin.pipes.util.PipeType;
import me.doozyz.plugin.pipes.PipesPlugin;

import javax.annotation.Nonnull;

public class PipeCommand extends AbstractCommandCollection {

    private final PipesPlugin plugin;

    public PipeCommand(PipesPlugin plugin) {
        super("pipes", "Pipes plugin admin commands");
        this.plugin = plugin;
        this.setPermissionGroup(GameMode.Creative);

        this.addSubCommand(new StatsCommand(plugin));
        this.addSubCommand(new VersionCommand(plugin));
        this.addSubCommand(new GiveCommand(plugin));
    }

    private static class StatsCommand extends CommandBase {
        private final PipesPlugin plugin;

        public StatsCommand(PipesPlugin plugin) {
            super("stats", "Show pipe network statistics");
            this.plugin = plugin;
            this.setPermissionGroup(GameMode.Creative);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            String stats = plugin.getNetworkManager().getStats();
            ctx.sendMessage(Message.raw("Pipe Network Statistics: " + stats));
        }
    }

    private static class VersionCommand extends CommandBase {
        private final PipesPlugin plugin;

        public VersionCommand(PipesPlugin plugin) {
            super("version", "Show plugin version");
            this.plugin = plugin;
            this.setPermissionGroup(GameMode.Creative);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            String version = plugin.getManifest().getVersion().toString();
            ctx.sendMessage(Message.raw("Pipes Plugin v" + version));
        }
    }

    private static class GiveCommand extends AbstractPlayerCommand {
        @Nonnull
        private final RequiredArg<String> typeArg = this.withRequiredArg(
            "type", "Pipe type: basic, copper, gold, or diamond", ArgTypes.STRING
        );
        @Nonnull
        private final DefaultArg<Integer> quantityArg = this.withDefaultArg(
            "quantity", "Number of pipes to give (1-64)", ArgTypes.INTEGER, 1, "1"
        );

        public GiveCommand(PipesPlugin plugin) {
            super("give", "Give pipe items to yourself");
            this.setPermissionGroup(GameMode.Creative);
        }

        @Override
        protected void execute(
            @Nonnull CommandContext context,
            @Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef,
            @Nonnull World world
        ) {
            Player playerComponent = store.getComponent(ref, Player.getComponentType());
            if (playerComponent == null) {
                context.sendMessage(Message.raw("Could not access player inventory."));
                return;
            }

            String typeStr = this.typeArg.get(context).toLowerCase();
            PipeType pipeType = switch (typeStr) {
                case "basic" -> PipeType.BASIC;
                default -> null;
            };

            if (pipeType == null) {
                context.sendMessage(Message.raw("Unknown pipe type: " + typeStr));
                context.sendMessage(Message.raw("Valid types: basic, copper, gold, diamond"));
                return;
            }

            Integer quantity = this.quantityArg.get(context);
            if (quantity < 1 || quantity > 64) {
                context.sendMessage(Message.raw("Quantity must be between 1 and 64."));
                return;
            }

            String itemId = pipeType.getItemTypeId();
            ItemStack itemStack = new ItemStack(itemId, quantity);

            ItemStackTransaction transaction = playerComponent.getInventory()
                .getCombinedHotbarFirst()
                .addItemStack(itemStack);

            ItemStack remainder = transaction.getRemainder();
            if (remainder != null && !remainder.isEmpty()) {
                context.sendMessage(Message.raw("Inventory full - could not give all items."));
            } else {
                context.sendMessage(Message.raw("Gave " + quantity + "x " + pipeType.name() + " Pipe."));
            }
        }
    }
}
