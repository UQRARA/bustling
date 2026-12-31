package dev.bustling;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.registries.DeferredRegister;

/** Use vanilla carriers so players without Bustling can join. */
public final class WorldItems {

    private WorldItems() {}

    public static void register(IEventBus bus) {
        var items = DeferredRegister.create(Registries.ITEM, "bustling");
        alias(items, "wand", "popped_chorus_fruit");
        alias(items, "region_editor", "popped_chorus_fruit");
        alias(items, "edit_tool", "phantom_membrane");
        alias(items, "object_editor", "phantom_membrane");
        alias(items, "point_tool", "nautilus_shell");
        alias(items, "copy_tool", "shulker_shell");
        alias(items, "world_panel", "heart_of_the_sea");
        alias(items, "client_settings", "heart_of_the_sea");
        alias(items, "district_tool", "heart_of_the_sea");
        alias(items, "crowd_diffuser", "spawner");
        alias(items, "diffusion_device", "spawner");
        alias(items, "sound_device", "spawner");
        items.register(bus);

        var blocks = DeferredRegister.create(Registries.BLOCK, "bustling");
        alias(blocks, "crowd_diffuser", "spawner");
        alias(blocks, "diffusion_device", "spawner");
        alias(blocks, "sound_device", "spawner");
        blocks.register(bus);

        if (FMLEnvironment.dist.isClient()) registerToolsTab(bus);
        DiffuserPowerPayload.register(ForgePackets.registration());
        DistrictDispatchPayload.register(ForgePackets.registration());
        LayoutPayloads.register(ForgePackets.registration());
        MinecraftForge.EVENT_BUS.addListener(WorldItems::registerCommands);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdCompute::onPermissionNodes);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdCompute::onServerStarting);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdCompute::onServerStopped);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdCompute::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(LevelNavigation::chunkUnloaded);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdCompute::onExplosionDetonate);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdCompute::onCrowdProjectileImpact);
        WantedTracker.SERVER.setScopeResolver((emitter, x, z) -> JurisdictionZones.scopeKey(ServerCrowdStore.emitters(), emitter, x, z));
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdCompute::onServerProjectileSweep);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdCompute::onMobSpawnPlacementCheck);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdCompute::onMobSpawnPositionCheck);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdCompute::onMobFinalizeSpawn);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdCompute::onPlayerLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdCompute::onPlayerLoggedOut);
        MinecraftForge.EVENT_BUS.addListener(DeviceBlocks::drop);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdStore::flushDevicePower);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdStore::checkpointIdle);
        MinecraftForge.EVENT_BUS.addListener(CrowdStructureLayouts::reload);
        MinecraftForge.EVENT_BUS.addListener(CrowdStructureLayouts::tick);
        MinecraftForge.EVENT_BUS.addListener(CrowdStructureLayouts::stopping);
        MinecraftForge.EVENT_BUS.addListener(CrowdStructureLayouts::stopped);
    }

    private static void alias(DeferredRegister<?> registry, String old, String vanilla) {
        // MC 1.20.1 Forge handles legacy aliases via MissingMappingsEvent if ever needed.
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

    private static final ToolItems.Kind[] TAB_ORDER = {
            ToolItems.Kind.REGION,
            ToolItems.Kind.POINT,
            ToolItems.Kind.OBJECT,
            ToolItems.Kind.COPY,
            ToolItems.Kind.SETTINGS,
            ToolItems.Kind.DISTRICT,
            ToolItems.Kind.DEVICE,
            ToolItems.Kind.SOUND_DEVICE
    };

    private static void addTools(CreativeModeTab.Output output) {
        for (ToolItems.Kind kind : TAB_ORDER) {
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
        LiteralArgumentBuilder<CommandSourceStack> sc = Commands.literal("servercompute")
                .requires(ServerCrowdCompute::hasPermission)
                .then(Commands.literal("on").executes(ctx -> {
                    ServerCrowdCompute.setEnabled(ctx.getSource().getServer(), true, ctx.getSource());
                    return ServerCrowdCompute.isEnabled() ? 1 : 0;
                }))
                .then(Commands.literal("off").executes(ctx -> {
                    ServerCrowdCompute.setEnabled(ctx.getSource().getServer(), false, ctx.getSource());
                    return 1;
                }))
                .then(Commands.literal("radius")
                        .then(Commands.argument("blocks", IntegerArgumentType.integer(16, 144)).executes(ctx -> {
                            ServerCrowdCompute.setActiveRadius(ctx.getSource().getServer(),
                                    IntegerArgumentType.getInteger(ctx, "blocks"), ctx.getSource());
                            return 1;
                        })))
                .then(Commands.literal("status").executes(ctx -> {
                    boolean active = ServerCrowdCompute.isEnabled();
                    ctx.getSource().sendSuccess(() -> {
                        if (!active) {
                            return Component.translatable("bustling.server_compute.status_off");
                        }
                        int scalePct = (int) Math.round(ServerCrowdCompute.perfScale() * 100.0);
                        String mspt = String.format(java.util.Locale.ROOT, "%.1f", ServerCrowdCompute.rollingMspt());
                        double avgCpu = ServerCrowdCompute.avgComputeMs();
                        double peakCpu = ServerCrowdCompute.peakComputeMs();
                        double cpuPct = (avgCpu / 50.0) * 100.0;
                        double totalKbps = ServerCrowdCompute.netKbps();
                        int players = Math.max(0, ServerCrowdCompute.onlinePlayerCount());
                        double perPlayerKbps = players > 0 ? totalKbps / players : 0.0;
                        return Component.translatable("bustling.server_compute.status_on")
                                .append(Component.literal(String.format(java.util.Locale.ROOT,
                                        " [groups=%d, count=%d/%d, radius=%dm, mspt=%sms, perfScale=%d%%, cpu=%.2fms/t(peak %.2fms, %.1f%%), net=%.1fKB/s(%d pkt/s, %.1fKB/s/人, actors/s=%d, players=%d)]",
                                        ServerCrowdCompute.activeGroupCount(),
                                        ServerCrowdCompute.allocatedTotal(),
                                        ServerCrowdCompute.requestedTotal(),
                                        ServerCrowdCompute.activeRadius(),
                                        mspt, scalePct,
                                        avgCpu, peakCpu, cpuPct,
                                        totalKbps, ServerCrowdCompute.netPacketsPerSec(),
                                        perPlayerKbps, ServerCrowdCompute.syncActorsPerSec(),
                                        players)));
                    }, false);
                    return active ? 1 : 0;
                }));
        event.getDispatcher().register(Commands.literal("bustling").then(give).then(sc));
    }
}
