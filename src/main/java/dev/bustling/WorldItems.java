package dev.bustling;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;

public final class WorldItems {
    static EntityType<CrowdNpcEntity> CROWD_NPC_ENTITY_TYPE;
    static Supplier<EntityType<CrowdNpcEntity>> CROWD_NPC_TYPE;
    private static boolean registered;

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

    private WorldItems() {}

    static void register() {
        if (registered) return;
        registered = true;

        CROWD_NPC_ENTITY_TYPE = Registry.register(
                BuiltInRegistries.ENTITY_TYPE,
                Compat1201.rl("bustling", "crowd_npc"),
                EntityType.Builder.<CrowdNpcEntity>of(CrowdNpcEntity::new, MobCategory.MISC)
                        .sized(0.6f, 1.8f)
                        .clientTrackingRange(10)
                        .build("bustling:crowd_npc"));
        CROWD_NPC_TYPE = () -> CROWD_NPC_ENTITY_TYPE;
        FabricDefaultAttributeRegistry.register(CROWD_NPC_ENTITY_TYPE, CrowdNpcEntity.createAttributes());

        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, Compat1201.rl("bustling", "tools"),
                FabricItemGroup.builder()
                        .title(Component.translatableWithFallback("itemGroup.bustling", "Bustling"))
                        .icon(ToolItems.Kind.REGION::stack)
                        .displayItems((parameters, output) -> {
                            for (ToolItems.Kind kind : TAB_ORDER) {
                                output.accept(kind.stack(), CreativeModeTab.TabVisibility.PARENT_TAB_ONLY);
                            }
                        }).build());

        DiffuserPowerPayload.register(FabricPackets.registration());
        DistrictDispatchPayload.register(FabricPackets.registration());
        LayoutPayloads.register(FabricPackets.registration());

        CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, environment) -> {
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
                    .then(Commands.argument("enabled", BoolArgumentType.bool()).executes(ctx -> {
                        boolean next = BoolArgumentType.getBool(ctx, "enabled");
                        ServerCrowdCompute.setEnabled(ctx.getSource().getServer(), next, ctx.getSource());
                        return ServerCrowdCompute.isEnabled() == next ? 1 : 0;
                    }))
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
            dispatcher.register(Commands.literal("bustling").then(give).then(sc));
        });

        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, blockEntity) ->
                DeviceBlocks.drop(world, player, pos, state));
        ServerChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> LevelNavigation.chunkUnloaded(world, chunk));
        WantedTracker.SERVER.setScopeResolver((emitter, x, z) ->
                JurisdictionZones.scopeKey(ServerCrowdStore.emitters(), emitter, x, z));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            ServerCrowdCompute.onServerTick(server);
            OpenWeaponCombat.onServerTick(server);
            ServerCrowdStore.flushDevicePower(server);
            ServerCrowdStore.checkpointIdle();
            CrowdStructureLayouts.tick(server);
        });
        CrowdStructureLayouts.reload(ResourceManagerHelper.get(PackType.SERVER_DATA));
        ServerCrowdCompute.registerFabricHooks();
    }
}
