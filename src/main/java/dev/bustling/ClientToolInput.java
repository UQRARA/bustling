package dev.bustling;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.lwjgl.glfw.GLFW;

public final class ClientToolInput {
    private static boolean deleteHeld;
    private ClientToolInput() {}

    public static void key(int keyCode, int action, int modifiers) {
        if (action != GLFW.GLFW_PRESS) return;
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            cancelEditor(Minecraft.getInstance());
            return;
        }
        if (keyCode != GLFW.GLFW_KEY_BACKSPACE) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null) return;
        if (ToolItems.isCopy(mc.player.getMainHandItem()) && CopyTool.hasClipboard()) {
            CopyTool.clearClipboard();
        }
    }

    static void tick() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || !mc.options.keyAttack.isDown()) deleteHeld = false;
        InfoPointTool.tick(mc);
        DistrictTool.tick();
    }

    public static boolean scroll(double delta) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || delta == 0.0) return false;
        var scrollKind = ToolItems.kind(mc.player.getMainHandItem());
        if (scrollKind == ToolItems.Kind.DISTRICT && Screen.hasAltDown()) {
            DistrictTool.toggleMode();
            return true;
        }
        if (scrollKind == ToolItems.Kind.SOUND_DEVICE && Screen.hasAltDown()) {
            SoundDeviceClient.cycleBuildChannel(delta > 0.0 ? 1 : -1);
            return true;
        }
        if (scrollKind != ToolItems.Kind.POINT) return false;
        if (Screen.hasAltDown()) {
            InfoPointTool.noteAltScrolled();
            InfoPointTool.cycle(delta > 0.0 ? 1 : -1);
            return true;
        }
        return InfoPointTool.scrollRotate(mc, delta);
    }

    public static boolean attack(Minecraft mc) {
        if (mc.player == null || mc.level == null || mc.screen != null) return false;
        if (NodeTool.active(mc)) return true;
        var kind = ToolItems.kind(mc.player.getMainHandItem());
        if (ToolConfig.mode == ToolConfig.Mode.DELETE && ToolItems.isRegion(mc.player.getMainHandItem())) {
            if (!deleteHeld) {
                deleteHeld = true;
                CrowdPresence.markInteractiveEdit();
                ClientOnly.place(mc.player);
            }
            return true;
        }
        if (kind == ToolItems.Kind.POINT) {
            if (!deleteHeld) {
                deleteHeld = true;
                CrowdPresence.markInteractiveEdit();
                InfoPointTool.attack(mc);
            }
            return true;
        }
        if (kind == ToolItems.Kind.DISTRICT) {
            if (!deleteHeld) {
                deleteHeld = true;
                CrowdPresence.markInteractiveEdit();
                DistrictTool.leftClick(mc);
            }
            return true;
        }
        if (kind == ToolItems.Kind.SETTINGS) {
            if (!deleteHeld) {
                deleteHeld = true;
                MapPlannerScreen.open(null);
            }
            return true;
        }
        return false;
    }

    public static boolean use(Minecraft mc) {
        if (mc.player == null || mc.level == null || mc.screen != null || mc.player.isSpectator()
                || mc.getOverlay() != null) return false;
        if (PolygonTool.onUse(mc)) return true;
        if (NodeTool.active(mc)) {
            NodeTool.resetCorner(mc);
            return true;
        }
        var stack = mc.player.getMainHandItem();
        var kind = ToolItems.kind(stack);
        boolean sneaking = mc.player.isShiftKeyDown();
        if (kind == null) {
            if (!sneaking && stack.isEmpty()
                    && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                    && mc.level.getBlockState(hit.getBlockPos()).is(Blocks.SPAWNER)) {
                var dimLoc = mc.level.dimension().location();
                if (ToolModels.isSoundDevice(dimLoc, hit.getBlockPos())) {
                    SoundDeviceScreen.open(SoundDeviceData.key(dimLoc.toString(),
                            hit.getBlockPos().getX(), hit.getBlockPos().getY(), hit.getBlockPos().getZ()));
                    return true;
                } else if (ToolModels.isDevice(dimLoc, hit.getBlockPos())) {
                    WorldHooks.openDiffuser.accept(DiffuserData.key(dimLoc.toString(),
                            hit.getBlockPos().getX(), hit.getBlockPos().getY(), hit.getBlockPos().getZ()));
                    return true;
                }
            }
            return false;
        }
        if (kind == ToolItems.Kind.DEVICE || kind == ToolItems.Kind.SOUND_DEVICE) {
            if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
                var dimLoc = mc.level.dimension().location();
                if (!sneaking && mc.level.getBlockState(hit.getBlockPos()).is(Blocks.SPAWNER)) {
                    if (kind == ToolItems.Kind.SOUND_DEVICE && ToolModels.isSoundDevice(dimLoc, hit.getBlockPos())) {
                        SoundDeviceScreen.open(SoundDeviceData.key(dimLoc.toString(),
                                hit.getBlockPos().getX(), hit.getBlockPos().getY(), hit.getBlockPos().getZ()));
                        return true;
                    }
                    if (kind == ToolItems.Kind.DEVICE && ToolModels.isDevice(dimLoc, hit.getBlockPos())) {
                        WorldHooks.openDiffuser.accept(DiffuserData.key(dimLoc.toString(),
                                hit.getBlockPos().getX(), hit.getBlockPos().getY(), hit.getBlockPos().getZ()));
                        return true;
                    }
                }
                BlockPlaceContext placeCtx = new BlockPlaceContext(mc.player, InteractionHand.MAIN_HAND, stack, hit);
                ClientDevicePlacements.expect(mc.level, placeCtx, kind == ToolItems.Kind.SOUND_DEVICE);
                if (kind == ToolItems.Kind.SOUND_DEVICE && placeCtx.canPlace()) {
                    SoundDeviceClient.notePlacement(mc.level, placeCtx.getClickedPos());
                }
            }
            return false;
        }
        CrowdPresence.markInteractiveEdit();
        switch (kind) {
            case REGION -> {
                if (ToolConfig.mode != ToolConfig.Mode.PATH) ClientOnly.openToolPanel(mc.player);
                else if (Screen.hasAltDown()) PathContinuation.step(false);
                else if (SelectionTool.activePath == null) ClientOnly.openToolPanel(mc.player);
                else {
                    SelectionTool.endPathWithFeedback();
                    ToolSounds.commit();
                    ToolHud.notify(Texts.tr("path.finished"));
                }
            }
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
        return true;
    }

    public static boolean cancelEditor(Minecraft mc) {
        if (mc.player == null || mc.level == null || mc.screen != null || mc.getOverlay() != null) return false;
        var kind = ToolItems.kind(mc.player.getMainHandItem());
        if (kind == ToolItems.Kind.DISTRICT && DistrictTool.cancelDraft()) return true;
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
}
