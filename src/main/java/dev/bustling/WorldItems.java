package dev.bustling;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** Tools and devices alias vanilla entries; CrowdNpcEntity provides optional server combat entities. */
public final class WorldItems {
    static RegistryObject<EntityType<CrowdNpcEntity>> CROWD_NPC_TYPE;

    private WorldItems() {}

    public static void register(IEventBus bus) {
        var entities = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, "bustling");
        CROWD_NPC_TYPE = entities.register("crowd_npc", () -> EntityType.Builder.<CrowdNpcEntity>of(
                        CrowdNpcEntity::new, MobCategory.MISC)
                .sized(0.6f, 1.8f)
                .clientTrackingRange(8)
                .updateInterval(2)
                .build("crowd_npc"));
        entities.register(bus);

        if (FMLEnvironment.dist.isClient()) registerToolsTab(bus);
        bus.addListener(WorldItems::registerEntityAttributes);
        DiffuserPowerPayload.register(ForgePackets.registration());
        LayoutPayloads.register(ForgePackets.registration());
        MinecraftForge.EVENT_BUS.addListener(WorldItems::registerCommands);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdCompute::onPermissionNodes);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdCompute::onServerStarting);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdCompute::onServerStopped);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdCompute::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdCompute::onExplosionDetonate);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdCompute::onEntityJoinLevel);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdCompute::onLivingDamage);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdCompute::onLivingDeath);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdCompute::onPlayerLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, DeviceBlocks::drop);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdStore::flushDevicePower);
        MinecraftForge.EVENT_BUS.addListener(ServerCrowdStore::checkpointIdle);
        MinecraftForge.EVENT_BUS.addListener(CrowdStructureLayouts::reload);
        MinecraftForge.EVENT_BUS.addListener(CrowdStructureLayouts::tick);
        MinecraftForge.EVENT_BUS.addListener(CrowdStructureLayouts::stopping);
        MinecraftForge.EVENT_BUS.addListener(CrowdStructureLayouts::stopped);
    }

    private static void registerEntityAttributes(EntityAttributeCreationEvent event) {
        if (CROWD_NPC_TYPE != null) {
            event.put(CROWD_NPC_TYPE.get(), CrowdNpcEntity.createAttributes().build());
        }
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
        LiteralArgumentBuilder<CommandSourceStack> sc = Commands.literal("servercompute")
                .requires(ServerCrowdCompute::hasPermission)
                .then(Commands.literal("on").executes(ctx -> {
                    ServerCrowdCompute.setEnabled(ctx.getSource().getServer(), true, ctx.getSource());
                    return 1;
                }))
                .then(Commands.literal("off").executes(ctx -> {
                    ServerCrowdCompute.setEnabled(ctx.getSource().getServer(), false, ctx.getSource());
                    return 1;
                }))
                .then(Commands.literal("status").executes(ctx -> {
                    boolean active = ServerCrowdCompute.isEnabled();
                    ctx.getSource().sendSuccess(() -> Component.translatable(
                            active ? "bustling.server_compute.status_on" : "bustling.server_compute.status_off"), false);
                    return active ? 1 : 0;
                }));
        event.getDispatcher().register(Commands.literal("bustling").then(give).then(sc));
    }
}
