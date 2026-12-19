package dev.bustling;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

public final class ClientToolInput {
    private static boolean deleteHeld;
    private ClientToolInput() {}

    static void tick() {


        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || !mc.options.keyAttack.isDown()) deleteHeld = false;
    }

    static boolean scroll(double amount) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || amount == 0
                || ToolItems.kind(mc.player.getMainHandItem()) != ToolItems.Kind.POINT) return false;
        if (Screen.hasAltDown()) {
            InfoPointTool.cycle(amount > 0 ? 1 : -1);
            return true;
        }
        return InfoPointTool.scrollRotate(mc, amount);
    }

    static boolean attack(Minecraft mc) {
        var kind = ToolItems.kind(mc.player.getMainHandItem());
        boolean deleting = kind == ToolItems.Kind.REGION && ToolConfig.mode == ToolConfig.Mode.DELETE;
        if (!deleting && kind != ToolItems.Kind.POINT) return false;
        if (!deleteHeld) {
            deleteHeld = true;
            if (deleting) ClientOnly.place(mc.player);
            else InfoPointTool.attack(mc);
        }
        return true;
    }

    public static boolean use(Minecraft mc) {
        if (mc.player == null || mc.level == null || mc.screen != null || mc.player.isSpectator()
                || mc.getOverlay() != null || mc.player.isUsingItem()) return false;
        if (useEditor(mc)) return true;
        var hand = mc.player.getMainHandItem().isEmpty() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        var stack = mc.player.getItemInHand(hand);
        var kind = ToolItems.kind(stack);
        if (kind == null) {
            if (mc.player.getMainHandItem().isEmpty()
                    && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                    && mc.level.getBlockState(hit.getBlockPos()).is(Blocks.SPAWNER)
                    && ToolModels.isDevice(mc.level.dimension().location(), hit.getBlockPos())) {
                WorldHooks.openDiffuser.accept(DiffuserData.key(mc.level.dimension().location().toString(),
                        hit.getBlockPos().getX(), hit.getBlockPos().getY(), hit.getBlockPos().getZ()));
                return true;
            }
            return false;
        }
        if (kind == ToolItems.Kind.DEVICE) {
            if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
                ClientDevicePlacements.expect(mc.level, new BlockPlaceContext(mc.player, hand, stack, hit));
            }
            return false;
        }
        switch (kind) {
            case REGION -> ClientOnly.openToolPanel(mc.player);
            case OBJECT -> ClientOnly.openEditPanel(mc.player);
            case COPY -> {
                if (Screen.hasAltDown()) mc.setScreen(new CopyFilterScreen());
                else CopyTool.paste(mc.player);
            }
            case SETTINGS -> WorldHooks.openPanel.run();
            case POINT -> InfoPointTool.open(mc);
            case DEVICE -> throw new IllegalStateException("Handled by vanilla placement");
        }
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

}
