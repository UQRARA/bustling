package dev.bustling;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

public final class ClientToolInput {
    private static boolean deleteHeld;
    private ClientToolInput() {}

    static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || !mc.options.keyAttack.isDown()) deleteHeld = false;
        InfoPointTool.tick(mc);
        DistrictTool.tick(event);
    }

    static void scroll(InputEvent.MouseScrollingEvent event) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || event.getScrollDeltaY() == 0) return;
        var scrollKind = ToolItems.kind(mc.player.getMainHandItem());
        if (scrollKind == ToolItems.Kind.DISTRICT && Screen.hasAltDown()) {
            DistrictTool.toggleMode();
            event.setCanceled(true);
            return;
        }
        if (scrollKind != ToolItems.Kind.POINT) return;
        if (Screen.hasAltDown()) {
            InfoPointTool.noteAltScrolled();
            InfoPointTool.cycle(event.getScrollDeltaY() > 0 ? 1 : -1);
            event.setCanceled(true);
        } else if (InfoPointTool.scrollRotate(mc, event.getScrollDeltaY())) {
            event.setCanceled(true);
        }
    }

    static void use(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null) return;
        if (NodeTool.active(mc) && (event.isAttack() || event.isUseItem())) {
            if (event.isUseItem()) NodeTool.resetCorner(mc);
            cancel(event);
            return;
        }
        if (event.isAttack() && ToolConfig.mode == ToolConfig.Mode.DELETE && ToolItems.isRegion(mc.player.getMainHandItem())) {
            cancel(event);
            if (deleteHeld) return;
            deleteHeld = true;
            ClientOnly.place(mc.player);
            return;
        }
        if (event.isAttack() && ToolItems.kind(mc.player.getMainHandItem()) == ToolItems.Kind.POINT) {
            cancel(event);
            if (deleteHeld) return;
            deleteHeld = true;
            InfoPointTool.attack(mc);
            return;
        }
        if (event.isAttack() && ToolItems.kind(mc.player.getMainHandItem()) == ToolItems.Kind.DISTRICT) {
            cancel(event);
            if (deleteHeld) return;
            deleteHeld = true;
            DistrictTool.leftClick(mc);
            return;
        }
        if (event.isAttack() && ToolItems.kind(mc.player.getMainHandItem()) == ToolItems.Kind.SETTINGS) {
            cancel(event);
            if (deleteHeld) return;
            deleteHeld = true;
            MapPlannerScreen.open(null);
            return;
        }
        if (!event.isUseItem()) return;
        if (event.getHand() == InteractionHand.MAIN_HAND && useEditor(mc)) {
            cancel(event);
            return;
        }
        var hand = event.getHand();
        var stack = mc.player.getItemInHand(hand);
        var kind = ToolItems.kind(stack);
        if (kind == null) {
            if (hand == InteractionHand.MAIN_HAND && stack.isEmpty()
                    && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                    && mc.level.getBlockState(hit.getBlockPos()).is(Blocks.SPAWNER)
                    && ToolModels.isDevice(mc.level.dimension().location(), hit.getBlockPos())) {
                cancel(event);
                WorldHooks.openDiffuser.accept(DiffuserData.key(mc.level.dimension().location().toString(),
                        hit.getBlockPos().getX(), hit.getBlockPos().getY(), hit.getBlockPos().getZ()));
            }
            return;
        }
        if (kind == ToolItems.Kind.DEVICE) {
            if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
                ClientDevicePlacements.expect(mc.level, new BlockPlaceContext(mc.player, hand, stack, hit));
            }
            return;
        }
        cancel(event);
        switch (kind) {
            case REGION -> ClientOnly.openToolPanel(mc.player);
            case OBJECT -> ClientOnly.openEditPanel(mc.player);
            case COPY -> {
                if (Screen.hasAltDown()) mc.setScreen(new CopyFilterScreen());
                else CopyTool.paste(mc.player);
            }
            case SETTINGS -> WorldHooks.openPanel.run();
            case POINT -> InfoPointTool.rightClick(mc);
            case DISTRICT -> DistrictTool.rightClick(mc);
            case DEVICE -> {}
        }
    }

    public static boolean useEditor(Minecraft mc) {
        if (mc.player == null || mc.level == null || mc.screen != null || mc.player.isSpectator()
                || mc.getOverlay() != null || mc.player.isUsingItem()) return false;
        var kind = ToolItems.kind(mc.player.getMainHandItem());
        if (kind == ToolItems.Kind.OBJECT) {
            ClientOnly.openEditPanel(mc.player);
            return true;
        }
        if (kind == ToolItems.Kind.DISTRICT) {
            DistrictTool.rightClick(mc);
            return true;
        }
        if (kind != ToolItems.Kind.REGION) return false;
        if (NodeTool.active(mc)) NodeTool.resetCorner(mc);
        else if (ToolConfig.mode != ToolConfig.Mode.PATH) ClientOnly.openToolPanel(mc.player);
        else if (Screen.hasAltDown()) PathContinuation.step(false);
        else if (SelectionTool.activePath == null) ClientOnly.openToolPanel(mc.player);
        else {
            SelectionTool.endPathWithFeedback();
            ToolSounds.commit();
            ToolHud.notify(Texts.tr("path.finished"));
        }
        return true;
    }

    private static void cancel(InputEvent.InteractionKeyMappingTriggered event) {
        event.setCanceled(true);
        event.setSwingHand(false);
    }
}
