package dev.bustling;

import java.util.EnumSet;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

public final class CopyTool {
    private static CrowdData.Emitter template;
    private static EnumSet<CrowdSettings.Field> captured = EnumSet.noneOf(CrowdSettings.Field.class);
    private static long actionUntil;
    private static boolean pasted;

    private CopyTool() {}

    public static boolean hasClipboard() {
        return template != null;
    }

    public static void copy(Player player) {
        Vec3 hit = ClientOnly.raycast(player, 70);
        CrowdData.Emitter target = target(player, hit);
        copySettings(target);
    }

    static boolean copySettings(CrowdData.Emitter source) {
        source = PathBranches.owner(source);
        if (source == null) return false;
        if (NodeGeometry.inverted(source)) {
            ToolHud.notify(Texts.tr("edit.inverted_locked"));
            return false;
        }
        var fields = CrowdSettings.clipboardFieldsFor(WorldSystem.copyFields, source);
        if (fields.isEmpty()) {
            ToolHud.notify(Texts.tr("copy.no_fields"));
            return false;
        }
        template = CrowdSettings.snapshot(source, fields);
        captured = fields;
        pasted = false;
        actionUntil = System.currentTimeMillis() + 2000;
        ToolUi.flash();
        ToolSounds.copied();
        return true;
    }

    public static void paste(Player player) {
        if (template == null) return;
        Vec3 hit = ClientOnly.raycast(player, 70);
        CrowdData.Emitter target = target(player, hit);
        if (pasteSettings(target)) PasteEffects.committed(player, hit, target);
    }

    static boolean pasteSettings(CrowdData.Emitter target) {
        target = PathBranches.owner(target);
        if (template == null || target == null) return false;
        if (NodeGeometry.inverted(target)) {
            ToolHud.notify(Texts.tr("edit.inverted_locked"));
            return false;
        }
        var fields = captured.clone();
        fields.retainAll(CrowdSettings.clipboardFieldsFor(WorldSystem.copyFields, target));
        if (!ClientCrowdStore.supportsDevicePower()) fields.remove(CrowdSettings.Field.REDSTONE);
        if (!CrowdSettings.paste(target, template, fields)) {
            ToolHud.notify(Texts.tr("copy.no_fields"));
            return false;
        }
        CrowdData.save();
        ToolSounds.pasted();
        pasted = true;
        actionUntil = System.currentTimeMillis() + 2000;
        ToolUi.flash();
        return true;
    }

    private static CrowdData.Emitter target(Player player, Vec3 hit) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || player == null) return null;
        String dimension = mc.level.dimension().location().toString();
        CrowdData.Emitter device = DiffuserClient.target(dimension, player.getEyePosition(), player.getViewVector(1), hit);
        return device == null ? DeleteTool.findAt(hit) : device;
    }

    public static String stateText() {
        if (System.currentTimeMillis() <= actionUntil) {
            return Texts.tr(pasted ? "notice.pasted" : "notice.copied");
        }
        return Texts.tr(hasClipboard() ? "notice.clipboard_ready" : "notice.clipboard_empty");
    }

    public static int stateColor() {
        long now = System.currentTimeMillis();
        if (now <= actionUntil) return pasted ? -11141274 : -11172;
        return hasClipboard() && now / 400 % 2 == 0 ? -10700545 : -6645094;
    }
}
