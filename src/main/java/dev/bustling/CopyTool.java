package dev.bustling;

import java.util.EnumSet;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

public final class CopyTool {
    private static CrowdData.Emitter template;
    private static EnumSet<CrowdSettings.Field> captured = EnumSet.noneOf(CrowdSettings.Field.class);
    private static String copiedKind = "";
    private static long actionUntil;
    private static boolean pasted;

    private CopyTool() {}

    public static boolean hasClipboard() {
        return template != null;
    }

    public static void clearClipboard() {
        if (template == null) return;
        template = null;
        captured = EnumSet.noneOf(CrowdSettings.Field.class);
        copiedKind = "";
        pasted = false;
        actionUntil = 0L;
        ToolUi.flash();
        ToolSounds.remove();
        ToolHud.notify(Texts.tr("notice.clipboard_cleared"));
    }

    private static String describeKind(CrowdData.Emitter row) {
        if (row == null) return "";
        if (InfoPoints.isPoint(row)) {
            return Texts.tr("copy.kind.point", Texts.tr("point." + InfoPoints.type(row).key()));
        }
        if (SoundDeviceData.isSoundDevice(row)) return Texts.tr("copy.kind.sound_device");
        if (DiffuserData.isDiffuser(row)) return Texts.tr("copy.kind.diffuser");
        if (row.isLine()) return Texts.tr("copy.kind.path");
        return Texts.tr("copy.kind.area");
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
        if (InfoPoints.isPoint(source)) {
            CrowdData.Emitter snap = new CrowdData.Emitter("point-copy", "point");
            snap.type = "point";
            snap.pointType = source.pointType;
            snap.pointWeight = source.pointWeight;
            snap.pointRadius = source.pointRadius;
            snap.pointStay = source.pointStay;
            snap.pointYaw = source.pointYaw;
            snap.spawnTarget = source.spawnTarget;
            snap.spawnCount = source.spawnCount;
            snap.spawnMode = source.spawnMode;
            snap.waypointChain = source.waypointChain;
            snap.enabled = source.enabled;
            template = snap;
            captured = EnumSet.noneOf(CrowdSettings.Field.class);
            copiedKind = describeKind(source);
            pasted = false;
            actionUntil = System.currentTimeMillis() + 2200;
            ToolUi.flash();
            ToolSounds.copied();
            return true;
        }
        if (SoundDeviceData.isSoundDevice(source)) {
            // Copy ALL Sound Field Device v2 + v3 acoustic settings cleanly (preserving target mount on paste)
            CrowdData.Emitter snap = new CrowdData.Emitter("sound-copy", SoundDeviceData.TYPE);
            snap.type = SoundDeviceData.TYPE;
            SoundDeviceData.applySettings(snap, source);
            snap.redstoneControlled = Boolean.TRUE.equals(source.redstoneControlled);
            snap.soundMount = null;
            snap.soundNodeIndex = null;
            template = snap;
            captured = EnumSet.noneOf(CrowdSettings.Field.class);
            copiedKind = describeKind(source);
            pasted = false;
            actionUntil = System.currentTimeMillis() + 2200;
            ToolUi.flash();
            ToolSounds.copied();
            return true;
        }
        var fields = CrowdSettings.clipboardFieldsFor(WorldSystem.copyFields, source);
        if (fields.isEmpty()) {
            ToolHud.notify(Texts.tr("copy.no_fields"));
            return false;
        }
        template = CrowdSettings.snapshot(source, fields);
        captured = fields;
        copiedKind = describeKind(source);
        pasted = false;
        actionUntil = System.currentTimeMillis() + 2200;
        ToolUi.flash();
        ToolSounds.copied();
        return true;
    }

    public static void paste(Player player) {
        if (template == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || player == null) return;
        if (InfoPoints.isPoint(template)) {
            pastePoint(mc, player);
            return;
        }
        Vec3 hit = ClientOnly.raycast(player, 70);
        CrowdData.Emitter target = target(player, hit);
        if (SoundDeviceData.isSoundDevice(template)) {
            if (target == null || !SoundDeviceData.isSoundDevice(target)) {
                ToolHud.notify(Texts.tr("copy.no_fields"));
                return;
            }
            if (!ClientCrowdStore.planningReady()) return;
            String prevChannel = SoundDeviceData.channel(target);
            SoundDeviceData.applySettings(target, template);
            String newChannel = SoundDeviceData.channel(target);
            if (!newChannel.isEmpty() && (!newChannel.equalsIgnoreCase(prevChannel) || SoundDeviceData.nodeIndex(target) <= 0)) {
                target.soundNodeIndex = SoundDeviceData.nextFreeNodeIndex(CrowdData.EMITTERS, target.dim, newChannel, target);
            } else if (newChannel.isEmpty()) {
                target.soundNodeIndex = null;
            }
            if (!ClientCrowdStore.supportsDevicePower()) {
                target.redstoneControlled = false;
            }
            SoundDeviceData.refresh(target);
            CrowdData.save();
            ToolSounds.pasted();
            pasted = true;
            actionUntil = System.currentTimeMillis() + 2200;
            ToolUi.flash();
            PasteEffects.committed(player, hit, target);
            return;
        }
        if (pasteSettings(target)) PasteEffects.committed(player, hit, target);
    }

    /** Compute 5-degree snapped yaw matching the player's current facing direction (same convention as InfoPointTool). */
    static double facingYawDegrees(double lookX, double lookZ, float fallbackYRotDeg) {
        double dx = lookX, dz = lookZ;
        if (Math.hypot(dx, dz) <= 1e-4) {
            double rad = Math.toRadians(fallbackYRotDeg);
            dx = -Math.sin(rad);
            dz = Math.cos(rad);
        }
        double yawDeg = Math.toDegrees(Math.atan2(dx, dz));
        double snapped = Math.round(yawDeg / 5.0) * 5.0 % 360.0;
        if (snapped < 0.0) snapped += 360.0;
        return snapped;
    }

    private static double facingYaw(Player player) {
        Vec3 look = player.getViewVector(1.0f);
        return facingYawDegrees(look.x, look.z, player.getYRot());
    }

    private static void pastePoint(Minecraft mc, Player player) {
        if (!ClientCrowdStore.planningReady()) return;
        String dim = mc.level.dimension().location().toString();
        double playerYaw = facingYaw(player);
        CrowdData.Emitter existing = LayoutFilter.shows(LayoutFilter.Kind.POINT) ? InfoPointTool.hovered(mc) : null;
        if (existing != null && InfoPoints.isPoint(existing)) {
            InfoPoints.Type srcType = InfoPoints.type(template);
            InfoPoints.Type dstType = InfoPoints.type(existing);
            if (srcType != InfoPoints.Type.WAYPOINT && dstType != InfoPoints.Type.WAYPOINT) {
                existing.pointType = srcType.key();
                existing.pointWeight = template.pointWeight;
                existing.pointRadius = template.pointRadius;
                existing.pointStay = template.pointStay;
                existing.pointYaw = (srcType == InfoPoints.Type.SPAWN || template.pointYaw != null) ? playerYaw : null;
                existing.spawnTarget = template.spawnTarget;
                existing.spawnCount = template.spawnCount;
                existing.spawnMode = template.spawnMode;
                existing.waypointChain = template.waypointChain;
                existing.enabled = template.enabled;
                CrowdData.save();
                ToolSounds.pasted();
                pasted = true;
                actionUntil = System.currentTimeMillis() + 2200;
                ToolUi.flash();
                PasteEffects.committed(player, new Vec3(existing.a[0], existing.a[1], existing.a[2]), existing);
                return;
            }
        }
        Vec3 loc = ToolAim.layoutRay(player, 70);
        if (loc == null) return;
        if (SablePlots.reserved(mc.level, loc.x, loc.z)) {
            ToolHud.notify(Texts.tr("notice.sable_devices_only"));
            return;
        }
        InfoPoints.Type srcType = InfoPoints.type(template);
        CrowdData.Emitter created = InfoPoints.create(dim, loc);
        created.pointType = srcType.key();
        created.pointWeight = template.pointWeight;
        created.pointRadius = template.pointRadius;
        created.pointStay = template.pointStay;
        created.pointYaw = (srcType == InfoPoints.Type.SPAWN || template.pointYaw != null) ? playerYaw : null;
        created.spawnTarget = template.spawnTarget;
        created.spawnCount = template.spawnCount;
        created.spawnMode = template.spawnMode;
        created.waypointChain = srcType == InfoPoints.Type.SPAWN ? template.waypointChain : null;
        created.enabled = template.enabled;
        if (srcType == InfoPoints.Type.WAYPOINT) {
            var owner = SpawnPoints.chainOwnerAt(dim, loc.x, loc.y, loc.z);
            String chain = InfoPoints.waypointChain(template);
            if (chain == null) chain = SpawnPoints.nextFreeChain(owner, dim);
            if (chain == null) {
                ToolHud.notify(Texts.tr("point.waypoint_limit"));
                return;
            }
            created.waypointChain = chain;
            created.waypointOrder = SpawnPoints.nextOrder(owner, dim, chain);
        }
        CrowdData.EMITTERS.add(created);
        CrowdData.save();
        ToolSounds.pasted();
        pasted = true;
        actionUntil = System.currentTimeMillis() + 2200;
        ToolUi.flash();
        PasteEffects.committed(player, loc, created);
    }

    static boolean pasteSettings(CrowdData.Emitter target) {
        if (!ClientCrowdStore.planningReady()) return false;
        target = PathBranches.owner(target);
        if (template == null || target == null) return false;
        if (InfoPoints.isPoint(template) || InfoPoints.isPoint(target)) return false;
        if (SoundDeviceData.isSoundDevice(template) || SoundDeviceData.isSoundDevice(target)) return false;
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
        actionUntil = System.currentTimeMillis() + 2200;
        ToolUi.flash();
        return true;
    }

    private static CrowdData.Emitter target(Player player, Vec3 hit) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || player == null) return null;
        if (LayoutFilter.shows(LayoutFilter.Kind.POINT)) {
            CrowdData.Emitter pt = InfoPointTool.hovered(mc);
            if (pt != null) return pt;
        }
        String dimension = mc.level.dimension().location().toString();
        CrowdData.Emitter soundDev = SoundDeviceClient.target(dimension, player.getEyePosition(), player.getViewVector(1), hit);
        if (soundDev != null) return soundDev;
        CrowdData.Emitter device = DiffuserClient.target(dimension, player.getEyePosition(), player.getViewVector(1), hit);
        return device == null ? DeleteTool.findAt(hit) : device;
    }

    public static String stateText() {
        String kind = copiedKind == null ? "" : copiedKind;
        if (System.currentTimeMillis() <= actionUntil) {
            if (pasted) {
                return kind.isEmpty() ? Texts.tr("notice.pasted") : Texts.tr("notice.pasted_kind", kind);
            }
            return kind.isEmpty() ? Texts.tr("notice.copied") : Texts.tr("notice.copied_kind", kind);
        }
        if (hasClipboard()) {
            return kind.isEmpty() ? Texts.tr("notice.copied") : Texts.tr("notice.copied_kind", kind);
        }
        return Texts.tr("notice.clipboard_empty");
    }

    public static int stateColor() {
        long now = System.currentTimeMillis();
        if (now <= actionUntil) return pasted ? -11141274 : -11172;
        return hasClipboard() && now / 400 % 2 == 0 ? -10700545 : -6645094;
    }
}
