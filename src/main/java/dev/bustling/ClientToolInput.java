package dev.bustling;
import net.minecraftforge.event.TickEvent;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.client.event.InputEvent;
import org.lwjgl.glfw.GLFW;

public final class ClientToolInput {
    private static boolean deleteHeld;
    private ClientToolInput() {}

    static void key(InputEvent.Key event) {
        if (event.getAction() != GLFW.GLFW_PRESS) return;
        if (event.getKey() != GLFW.GLFW_KEY_BACKSPACE) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null) return;
        if (ToolItems.isCopy(mc.player.getMainHandItem()) && CopyTool.hasClipboard()) {
            CopyTool.clearClipboard();
        }
    }

    static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || !mc.options.keyAttack.isDown()) deleteHeld = false;
        InfoPointTool.tick(mc);
        DistrictTool.tick(event);
    }

    static void scroll(InputEvent.MouseScrollingEvent event) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || event.getScrollDelta() == 0) return;
        var scrollKind = ToolItems.kind(mc.player.getMainHandItem());
        if (scrollKind == ToolItems.Kind.DISTRICT && Screen.hasAltDown()) {
            DistrictTool.toggleMode();
            event.setCanceled(true);
            return;
        }
        if (scrollKind == ToolItems.Kind.SOUND_DEVICE && Screen.hasAltDown()) {
            SoundDeviceClient.cycleBuildChannel(event.getScrollDelta() > 0 ? 1 : -1);
            event.setCanceled(true);
            return;
        }
        if (scrollKind != ToolItems.Kind.POINT) return;
        if (Screen.hasAltDown()) {
            InfoPointTool.noteAltScrolled();
            InfoPointTool.cycle(event.getScrollDelta() > 0 ? 1 : -1);
            event.setCanceled(true);
        } else if (InfoPointTool.scrollRotate(mc, event.getScrollDelta())) {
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
            CrowdPresence.markInteractiveEdit();
            ClientOnly.place(mc.player);
            return;
        }
        if (event.isAttack() && ToolItems.kind(mc.player.getMainHandItem()) == ToolItems.Kind.POINT) {
            cancel(event);
            if (deleteHeld) return;
            deleteHeld = true;
            CrowdPresence.markInteractiveEdit();
            InfoPointTool.attack(mc);
            return;
        }
        if (event.isPickBlock() && ToolItems.kind(mc.player.getMainHandItem()) == ToolItems.Kind.DISTRICT) {
            cancel(event);
            return;
        }
        if (event.isAttack() && ToolItems.kind(mc.player.getMainHandItem()) == ToolItems.Kind.DISTRICT) {
            cancel(event);
            if (deleteHeld) return;
            deleteHeld = true;
            CrowdPresence.markInteractiveEdit();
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
        boolean sneaking = mc.player.isShiftKeyDown();
        if (kind == null) {
            // Normal right-click (not sneaking) with empty hand opens Sound Device / Diffuser; Shift+Right-Click passes through!
            if (!sneaking && hand == InteractionHand.MAIN_HAND && stack.isEmpty()
                    && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                    && mc.level.getBlockState(hit.getBlockPos()).is(Blocks.SPAWNER)) {
                var dimLoc = mc.level.dimension().location();
                if (ToolModels.isSoundDevice(dimLoc, hit.getBlockPos())) {
                    cancel(event);
                    SoundDeviceScreen.open(SoundDeviceData.key(dimLoc.toString(),
                            hit.getBlockPos().getX(), hit.getBlockPos().getY(), hit.getBlockPos().getZ()));
                } else if (ToolModels.isDevice(dimLoc, hit.getBlockPos())) {
                    cancel(event);
                    WorldHooks.openDiffuser.accept(DiffuserData.key(dimLoc.toString(),
                            hit.getBlockPos().getX(), hit.getBlockPos().getY(), hit.getBlockPos().getZ()));
                }
            }
            return;
        }
        if (kind == ToolItems.Kind.DEVICE || kind == ToolItems.Kind.SOUND_DEVICE) {
            if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
                var dimLoc = mc.level.dimension().location();
                // Allow Shift+Right-Click to place adjacent devices against an existing device!
                if (!sneaking && mc.level.getBlockState(hit.getBlockPos()).is(Blocks.SPAWNER)) {
                    if (kind == ToolItems.Kind.SOUND_DEVICE && ToolModels.isSoundDevice(dimLoc, hit.getBlockPos())) {
                        cancel(event);
                        SoundDeviceScreen.open(SoundDeviceData.key(dimLoc.toString(),
                                hit.getBlockPos().getX(), hit.getBlockPos().getY(), hit.getBlockPos().getZ()));
                        return;
                    }
                    if (kind == ToolItems.Kind.DEVICE && ToolModels.isDevice(dimLoc, hit.getBlockPos())) {
                        cancel(event);
                        WorldHooks.openDiffuser.accept(DiffuserData.key(dimLoc.toString(),
                                hit.getBlockPos().getX(), hit.getBlockPos().getY(), hit.getBlockPos().getZ()));
                        return;
                    }
                }
                BlockPlaceContext placeCtx = new BlockPlaceContext(mc.player, hand, stack, hit);
                ClientDevicePlacements.expect(mc.level, placeCtx, kind == ToolItems.Kind.SOUND_DEVICE);
                if (kind == ToolItems.Kind.SOUND_DEVICE && placeCtx.canPlace()) {
                    SoundDeviceClient.notePlacement(mc.level, placeCtx.getClickedPos());
                }
            }
            return;
        }
        cancel(event);
        CrowdPresence.markInteractiveEdit();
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
            case DEVICE, SOUND_DEVICE -> {}
        }
    }

    public static boolean cancelEditor(Minecraft mc) {
        if (mc.player == null || mc.level == null || mc.screen != null || mc.getOverlay() != null) return false;
        var kind = ToolItems.kind(mc.player.getMainHandItem());
        if (kind == ToolItems.Kind.DISTRICT && DistrictTool.cancelDraft()) {
            return true;
        }
        if (kind == ToolItems.Kind.POINT && InfoPointTool.hasPendingRadius()) {
            InfoPointTool.cancelPendingRadius();
            ToolSounds.step(false);
            ToolHud.notify(Texts.tr("point.radius_cancelled"));
            return true;
        }
        return false;
    }

    public static boolean pickEditor(Minecraft mc) {
        if (mc.player == null || mc.level == null || mc.screen != null || mc.player.isSpectator()
                || mc.getOverlay() != null) return false;
        if (ToolItems.kind(mc.player.getMainHandItem()) != ToolItems.Kind.DISTRICT) return false;
        DistrictTool.middleClickDispatch(mc);
        return true;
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
