package dev.bustling;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.minecraft.commands.Commands;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.item.CreativeModeTab;

public final class WorldItems {
    private WorldItems() {}

    static void register() {
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, new ResourceLocation("bustling", "tools"),
                FabricItemGroup.builder()
                        .title(Component.translatableWithFallback("itemGroup.bustling", "Bustling"))
                        .icon(ToolItems.Kind.REGION::stack)
                        .displayItems((parameters, output) -> {
                            for (var kind : ToolItems.Kind.values()) {
                                output.accept(kind.stack(), CreativeModeTab.TabVisibility.PARENT_TAB_ONLY);
                            }
                        }).build());
        DiffuserPowerPayload.register(FabricPackets.registration());
        LayoutPayloads.register(FabricPackets.registration());
        CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, environment) -> {
            var give = Commands.literal("give").requires(source -> source.hasPermission(2));
            for (var kind : ToolItems.Kind.values()) {
                give.then(Commands.literal(kind.id).executes(context -> {
                    var player = context.getSource().getPlayerOrException();
                    var stack = kind.stack();
                    if (!player.getInventory().add(stack)) player.drop(stack, false);
                    return 1;
                }));
            }
            dispatcher.register(Commands.literal("bustling").then(give));
        });
        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, blockEntity) ->
                DeviceBlocks.drop(world, pos, state));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            ServerCrowdStore.flushDevicePower(server);
            ServerCrowdStore.checkpointIdle();
            CrowdStructureLayouts.tick(server);
        });
        CrowdStructureLayouts.reload(ResourceManagerHelper.get(PackType.SERVER_DATA));
    }
}
