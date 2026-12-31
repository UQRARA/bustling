package dev.bustling;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;

public final class ClientInit implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        CrowdData.reloadListener = () -> {
            SelectionTool.rebindAfterSync();
            EditTool.rebindAfterSync();
        };
        ToolHooks.openWandPanel = () -> {
            Minecraft mc = Minecraft.getInstance();
            ClientOnly.openToolPanel(mc.player);
        };
        ToolHooks.openEditPanel = () -> {
            Minecraft mc = Minecraft.getInstance();
            ClientOnly.openEditPanel(mc.player);
        };
        ToolHooks.paste = () -> {
            Minecraft mc = Minecraft.getInstance();
            CopyTool.paste(mc.player);
        };
        ToolHooks.copy = () -> {
            Minecraft mc = Minecraft.getInstance();
            CopyTool.copy(mc.player);
        };
        ToolHooks.wandTip = () -> ToolModeUi.currentLabel();
        ToolHooks.editTip = ClientOnly::editTip;
        ToolHooks.copyTip = ClientOnly::copyTip;
        CrowdData.load();
        ToolConfig.load();
        FabricPackets.Client.install();
        ClientOpenBootstrap.init();
        ClientChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> LevelNavigation.chunkUnloaded(world, chunk));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            AutoTest.onTick();
            CrowdDemo.onTick();
            DebugGive.onTick();
            SelectionTool.onTick();
            ClientSkinPacks.onClientTick();
        });
        WorldRenderEvents.AFTER_ENTITIES.register(CrowdRenderRange::draw);
        HudRenderCallback.EVENT.register((graphics, tickDelta) -> ToolHud.onRenderGui(graphics));
        ItemTooltipCallback.EVENT.register((stack, context, lines) -> ToolNames.addInstructions(stack, lines));
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> SelectionTool.onRegisterCommands(dispatcher));
        ToolModels.register();
        WorldClient.install();
    }

    public static boolean scroll(double amount) {
        if (ClientToolInput.scroll(amount)) return true;
        Minecraft mc = Minecraft.getInstance();
        if (amount == 0.0 || mc.screen != null || mc.player == null || !Screen.hasAltDown()
                || !ToolItems.isRegion(mc.player.getMainHandItem())) return false;
        ToolConfig.Mode[] modes = ToolConfig.Mode.values();
        ToolConfig.Mode mode = modes[Math.floorMod(ToolConfig.mode.ordinal() + (amount > 0.0 ? 1 : -1), modes.length)];
        if (ToolConfig.mode == ToolConfig.Mode.PATH && mode != ToolConfig.Mode.PATH) SelectionTool.endPath();
        ToolSounds.changeMode(mode);
        ToolConfig.save();
        ToolUi.flash();
        return true;
    }

    public static boolean attack(Minecraft mc) {
        if (mc.screen != null || mc.player == null || mc.level == null || mc.player.isSpectator()) return false;
        if (PolygonTool.onAttack(mc)) return true;
        if (NodeTool.attack(mc) || ClientToolInput.attack(mc)) return true;
        ItemStack stack = mc.player.getMainHandItem();
        if (ToolItems.isCopy(stack)) {
            CopyTool.copy(mc.player);
            return true;
        }
        if (ToolItems.isObject(stack) && EditTool.groundMode) {
            String block = EditTool.pickGroundBlock(mc.player);
            CrowdData.Emitter group = EditTool.selected();
            if (EditTool.pickTargetId != null) {
                for (CrowdData.Emitter row : CrowdData.EMITTERS) {
                    if (row.id.equals(EditTool.pickTargetId)) { group = row; break; }
                }
            }
            if (block != null && group != null) {
                if (Screen.hasAltDown()) EditTool.removeGroundBlock(group, block);
                else EditTool.addGroundBlock(group, block);
            }
            return true;
        }
        if (ToolItems.isObject(stack) && EditTool.selectMode) {
            EditTool.pickAtCrosshair(mc.player, Screen.hasAltDown());
            return true;
        }
        if (ToolItems.kind(stack) == null && CrowdRagdolls.tryMeleeAttack(mc)) return true;
        if (!ToolItems.isRegion(stack)) return false;
        WandLaser.placeFromAttack(mc.player);
        return true;
    }
}
