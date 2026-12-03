package dev.bustling;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.registries.DeferredRegister;

/** Only aliases are added to vanilla registries. Tools and devices use existing vanilla entries. */
public final class WorldItems {
    private WorldItems() {}

    public static void register(IEventBus bus) {
        if (FMLEnvironment.dist.isClient()) registerToolsTab(bus);
        DiffuserPowerPayload.register(ForgePackets.registration());
        LayoutPayloads.register(ForgePackets.registration());
        MinecraftForge.EVENT_BUS.addListener(WorldItems::registerCommands);
        MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, DeviceBlocks::drop);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdStore::flushDevicePower);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdStore::checkpointIdle);
        MinecraftForge.EVENT_BUS.addListener(CrowdStructureLayouts::reload);
        MinecraftForge.EVENT_BUS.addListener(CrowdStructureLayouts::tick);
        MinecraftForge.EVENT_BUS.addListener(CrowdStructureLayouts::stopping);
        MinecraftForge.EVENT_BUS.addListener(CrowdStructureLayouts::stopped);
    }

    private static void registerToolsTab(IEventBus bus) {
        var tabs = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, "bustling");
        tabs.register("tools", () -> CreativeModeTab.builder()
                .title(Component.translatableWithFallback("itemGroup.bustling", "Bustling"))
                .icon(ToolItems.Kind.REGION::stack)
                .displayItems((parameters, output) -> addTools(output))
                .build());
        tabs.register(bus);
    }

    private static void addTools(CreativeModeTab.Output output) {
        for (ToolItems.Kind kind : ToolItems.Kind.values()) {
            output.accept(kind.stack(), CreativeModeTab.TabVisibility.PARENT_TAB_ONLY);
        }
    }

    private static void registerCommands(RegisterCommandsEvent event) {
        LiteralArgumentBuilder<CommandSourceStack> give = Commands.literal("give")
                .requires(source -> source.hasPermission(2));
        for (ToolItems.Kind kind : ToolItems.Kind.values()) {
            give.then(Commands.literal(kind.id).executes(ctx -> {
                ServerPlayer player = ctx.getSource().getPlayerOrException();
                ItemStack stack = kind.stack();
                if (!player.getInventory().add(stack)) player.drop(stack, false);
                return 1;
            }));
        }
        event.getDispatcher().register(Commands.literal("bustling").then(give));
    }
}
