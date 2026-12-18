package dev.bustling;

import static dev.bustling.Texts.tr;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * Unified Squad Card-Grid Editor (统一编队卡片界面).
 * Shared across Object Editor (EditScreen), District Armed Forces (JurisdictionScreen), and Saved Presets.
 *
 * Layout mirrors a clean 3D character portrait grid:
 *   - Top bar: Squad name, formation mode, copies, size (direct typing + wheel), spacing.
 *   - Center grid: Live 3D rendered unit cards wearing their exact single-person equipment.
 *     Top-right of every card: [Single-Person Gear] button + [近战 -> 远程 -> 逃避] behavior pill.
 *   - Footer: Reuse Object Editor's SkinPack/YSM picker & EditTool world entity picker, Mount, Save/Apply Preset.
 */
final class SquadCardScreen extends UiScreen {
    private static final int CARD_GAP = 6;
    private static final int LABEL_H = 16;

    private record UnitCard(int unitIndex, String name, CrowdData.Emitter.MobWeight previewMob,
                            CrowdTeams.CombatRole role, CrowdLoadouts.Profile equipment, boolean canRemove,
                            int x, int y, int w, int h, int portraitH,
                            int equipX, int equipY, int equipSz,
                            int roleX, int roleY, int roleW, int roleH,
                            int delX, int delY, int delSz) {}

    private final Screen parent;
    private final CrowdData.Emitter owner;       // non-null in live squad mode
    private final int teamIndex;                 // >= 0 in live squad mode
    private final String presetId;               // non-null in preset edit mode
    private final CrowdData.Emitter applyTarget; // optional target for "Apply Preset" button
    private final Runnable onChanged;

    private EditBox nameBox;
    private UiButton modeBtn, mountBtn, primaryActionBtn;
    private UiValue copiesVal, sizeVal, spacingVal;
    private boolean syncingName;
    private boolean nameDirty;
    private long nameSaveAtMs;

    private int gridX, gridY, gridW, gridH, scrollOffset, contentHeight;
    private final List<UnitCard> cards = new ArrayList<>();
    private final Set<Integer> failedPreviewUnits = new java.util.HashSet<>();
    private String notice = "";
    private int noticeColor = 0xff6ee7b7;
    private long noticeUntilMs;

    private SquadCardScreen(Screen parent, CrowdData.Emitter owner, int teamIndex,
                            String presetId, CrowdData.Emitter applyTarget, Runnable onChanged) {
        super(tr(presetId != null ? "squad_card.title_preset" : "squad_card.title"));
        this.parent = parent;
        this.owner = owner;
        this.teamIndex = teamIndex;
        this.presetId = presetId;
        this.applyTarget = applyTarget;
        this.onChanged = onChanged;
    }

    static SquadCardScreen forLiveSquad(Screen parent, CrowdData.Emitter owner, int teamIndex, Runnable onChanged) {
        return new SquadCardScreen(parent, owner, teamIndex, null, null, onChanged);
    }

    static SquadCardScreen forPreset(Screen parent, String presetId, CrowdData.Emitter applyTarget, Runnable onChanged) {
        return new SquadCardScreen(parent, null, -1, presetId, applyTarget, onChanged);
    }

    private boolean isPresetMode() { return presetId != null; }

    private CrowdTeams.Team liveTeam() {
        if (owner == null) return null;
        var list = CrowdTeams.of(owner);
        return teamIndex >= 0 && teamIndex < list.size() ? list.get(teamIndex) : null;
    }

    private SquadPresets.Preset currentPreset() {
        return presetId == null ? null : SquadPresets.findById(presetId);
    }

    private String currentSquadName() {
        if (isPresetMode()) {
            var p = currentPreset();
            return p == null ? "" : p.name();
        }
        var t = liveTeam();
        if (t == null) return "";
        if (t.byObject()) {
            if (t.id() != null && !t.id().isBlank()) return t.id();
            return tr("team.default_id", CrowdTeams.numberOf(CrowdTeams.of(owner), t));
        }
        return tr("team.default_id", teamIndex + 1);
    }

    private CrowdTeams.Mode currentMode() {
        if (isPresetMode()) {
            var p = currentPreset();
            return p == null || p.mode() == null ? CrowdTeams.Mode.COLUMN : p.mode();
        }
        var t = liveTeam();
        return t == null || t.mode() == null ? CrowdTeams.Mode.COLUMN : t.mode();
    }

    @Override protected Screen parentScreen() { return parent; }
    @Override protected int nominalWidth() { return 444; }
    @Override protected int nominalHeight() { return 284; }
    @Override protected int accentColor() { return isPresetMode() ? 0x34D399 : 0xF59E0B; }
    @Override protected int titleIcon() { return UiIcons.STAT_PEOPLE; }
    @Override protected boolean showReset() { return false; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected String backgroundMode() { return "edit"; }

    @Override protected String titleText() {
        String name = currentSquadName();
        String base = tr(isPresetMode() ? "squad_card.title_preset" : "squad_card.title");
        return name.isEmpty() ? base : base + "  ·  " + name;
    }

    @Override public void removed() {
        flushNameEdit();
        YsmClientModels.releasePreview("squad-card-ysm");
        super.removed();
    }

    @Override protected void buildWidgets() {
        UiRect area = bodyRect;
        int curY = area.y();
        int gap = 4;

        // Top Row: Name EditBox + Formation Mode + Copies + Size + Spacing (all inline, super clean!)
        int modeW = 46;
        int copiesW = 36;
        int sizeW = 36;
        int spacingW = 42;
        int rightBlock = modeW + copiesW + sizeW + spacingW + gap * 4;
        int nameW = Math.max(64, area.w() - rightBlock);

        nameBox = addRenderableWidget(new EditBox(font, area.x(), curY + 1, nameW, 15, Component.literal(tr("team.id"))));
        nameBox.setMaxLength(CrowdTeams.MAX_ID_LENGTH);
        syncingName = true;
        try {
            nameBox.setValue(currentSquadName());
        } finally {
            syncingName = false;
        }
        nameBox.setResponder(v -> {
            if (syncingName) return;
            nameDirty = true;
            nameSaveAtMs = System.currentTimeMillis() + 400L;
        });

        int rx = area.x() + nameW + gap;
        modeBtn = addRenderableWidget(new UiButton(rx, curY, modeW, 17,
                JurisdictionScreen.modeLabelPublic(currentMode()), -1, UiButton.Style.BUTTON, this::cycleMode)
                .accent(accent).tip(tr("jurisdiction.tip_cycle_mode")));
        rx += modeW + gap;

        copiesVal = addRenderableWidget(new UiValue(rx, curY + 1, copiesW, 15, 1, CrowdTeams.MAX_COPIES, 1,
                this::currentCopies, v -> setPopulation((int) Math.round(v), null), 0, true)
                .tip(tr("team.copies")));
        rx += copiesW + gap;

        sizeVal = addRenderableWidget(new UiValue(rx, curY + 1, sizeW, 15, 1, CrowdTeams.MAX_MEMBERS, 1,
                this::currentSize, v -> setPopulation(null, (int) Math.round(v)), 0, true)
                .tip(tr("jurisdiction.tip_squad_size_input")));
        rx += sizeW + gap;

        spacingVal = addRenderableWidget(new UiValue(rx, curY + 1, spacingW, 15, CrowdTeams.MIN_SPACING, CrowdTeams.MAX_SPACING, 0.05,
                this::currentSpacing, this::setSpacing, 2, true)
                .tip(tr("tool.spacing_tip")));

        curY += 22;

        // Footer bar (1 clean row)
        int footH = 18;
        int footY = area.bottom() - footH;
        gridX = area.x();
        gridY = curY;
        gridW = area.w();
        gridH = Math.max(70, footY - gridY - 5);

        mountBtn = null;
        primaryActionBtn = null;
        if (isPresetMode()) {
            boolean hasTarget = applyTarget != null;
            int btnCount = hasTarget ? 4 : 3;
            int bw = (area.w() - gap * (btnCount - 1)) / btnCount;
            int lastW = area.w() - (bw + gap) * (btnCount - 1);
            int bx = area.x();
            addRenderableWidget(new UiButton(bx, footY, bw, footH, tr("squad_card.add_skin_ysm"),
                    UiIcons.APPEARANCE_SKIN, UiButton.Style.BUTTON, this::openSkinPicker)
                    .accent(0x34D399).tip(tr("squad_card.add_skin_ysm_tip")));
            bx += bw + gap;
            addRenderableWidget(new UiButton(bx, footY, bw, footH, tr("squad_card.add_default"),
                    UiIcons.STAT_PEOPLE, UiButton.Style.BUTTON, this::addDefaultUnit)
                    .accent(0x38BDF8).tip(tr("squad_card.add_default_tip")));
            bx += bw + gap;
            if (hasTarget) {
                primaryActionBtn = addRenderableWidget(new UiButton(bx, footY, bw, footH, tr("preset.apply_btn"),
                        UiIcons.ACT_PLUS, UiButton.Style.BUTTON, this::applyCurrentPresetToTarget)
                        .accent(0xF59E0B));
                bx += bw + gap;
            }
            addRenderableWidget(new UiButton(bx, footY, lastW, footH, tr("common.back"),
                    UiIcons.NAV_LEFT, UiButton.Style.BUTTON, this::onClose));
        } else {
            int btnCount = 5;
            int bw = (area.w() - gap * (btnCount - 1)) / btnCount;
            int lastW = area.w() - (bw + gap) * (btnCount - 1);
            int bx = area.x();
            addRenderableWidget(new UiButton(bx, footY, bw, footH, tr("squad_card.add_skin_ysm"),
                    UiIcons.APPEARANCE_SKIN, UiButton.Style.BUTTON, this::openSkinPicker)
                    .accent(0x34D399).tip(tr("squad_card.add_skin_ysm_tip")));
            bx += bw + gap;
            addRenderableWidget(new UiButton(bx, footY, bw, footH, tr("squad_card.pick_world"),
                    UiIcons.ACT_PICK, UiButton.Style.BUTTON, this::beginWorldEntityPick)
                    .accent(0x38BDF8).tip(tr("squad_card.pick_world_tip")));
            bx += bw + gap;
            mountBtn = addRenderableWidget(new UiButton(bx, footY, bw, footH, tr("mount.button"),
                    UiIcons.MODE_WALK, UiButton.Style.BUTTON, this::openMount)
                    .accent(0xCBB179).tip(tr("mount.button_tip")));
            bx += bw + gap;
            primaryActionBtn = addRenderableWidget(new UiButton(bx, footY, bw, footH, tr("preset.save_short"),
                    UiIcons.EQUIPMENT, UiButton.Style.BUTTON, this::openSaveAsPreset)
                    .accent(0x34D399).tip(tr("preset.save_group_tip")));
            bx += bw + gap;
            addRenderableWidget(new UiButton(bx, footY, lastW, footH, tr("common.back"),
                    UiIcons.NAV_LEFT, UiButton.Style.BUTTON, this::onClose));
        }

        rebuildCards();
    }

    private void showNotice(String msg, int color) {
        notice = msg == null ? "" : msg;
        noticeColor = color;
        noticeUntilMs = System.currentTimeMillis() + 2600L;
    }

    private void notifyChanged() {
        if (!isPresetMode()) {
            CrowdData.save();
            WorldSystem.invalidate();
        }
        if (onChanged != null) onChanged.run();
    }

    private double currentCopies() {
        if (isPresetMode()) {
            var p = currentPreset();
            return p == null ? 1 : p.copies();
        }
        var t = liveTeam();
        return t == null || !t.byObject() ? 1 : t.copiesCount();
    }

    private double currentSize() {
        if (isPresetMode()) {
            var p = currentPreset();
            return p == null ? 4 : p.size();
        }
        var t = liveTeam();
        return t == null ? 1 : (t.byObject() ? t.sizePerCopy() : t.members());
    }

    private double currentSpacing() {
        if (isPresetMode()) {
            var p = currentPreset();
            return p != null && p.spacing() != null ? p.spacing() : 1.0;
        }
        var t = liveTeam();
        double fallback = owner == null ? 1.0 : Math.clamp(owner.spacing, CrowdTeams.MIN_SPACING, CrowdTeams.MAX_SPACING);
        return t == null ? fallback : t.effectiveSpacing(fallback);
    }

    private void flushNameEdit() {
        if (!nameDirty || nameBox == null) return;
        nameDirty = false;
        nameSaveAtMs = 0L;
        String clean = SquadPresets.cleanName(nameBox.getValue());
        if (clean.isEmpty()) return;
        if (isPresetMode()) {
            var p = currentPreset();
            if (p != null && !clean.equals(p.name())) {
                SquadPresets.saveEdited(new SquadPresets.Preset(
                        p.id(), clean, p.mode(), p.copies(), p.size(), p.spacing(), p.mobs(), p.equipment(), p.mount()));
                notifyChanged();
            }
            return;
        }
        if (owner == null || !ClientCrowdStore.planningReady()) return;
        var list = new ArrayList<>(CrowdTeams.of(owner));
        if (teamIndex < 0 || teamIndex >= list.size()) return;
        var cur = list.get(teamIndex);
        if (!cur.byObject()) return;
        String def = tr("team.default_id", CrowdTeams.numberOf(list, cur));
        String stored = clean.equals(def) ? null : clean;
        if (java.util.Objects.equals(stored, cur.id())) return;
        list.set(teamIndex, cur.withId(stored));
        if (CrowdTeams.valid(list)) {
            owner.teams = List.copyOf(list);
            notifyChanged();
        }
    }

    private void cycleMode() {
        CrowdTeams.Mode[] all = CrowdTeams.Mode.values();
        CrowdTeams.Mode cur = currentMode();
        CrowdTeams.Mode next = all[(cur.ordinal() + 1) % all.length];
        if (!isPresetMode() && JurisdictionZones.isJurisdiction(owner) && next == CrowdTeams.Mode.WANDER) {
            next = CrowdTeams.Mode.COLUMN;
        }
        if (isPresetMode()) {
            var p = currentPreset();
            if (p == null) return;
            SquadPresets.saveEdited(new SquadPresets.Preset(
                    p.id(), p.name(), next, p.copies(), p.size(), p.spacing(), p.mobs(), p.equipment(), p.mount()));
            if (modeBtn != null) modeBtn.setLabel(JurisdictionScreen.modeLabelPublic(next));
            ToolSounds.step(true);
            notifyChanged();
            return;
        }
        if (owner == null || !ClientCrowdStore.planningReady()) return;
        var list = new ArrayList<>(CrowdTeams.of(owner));
        if (teamIndex < 0 || teamIndex >= list.size()) return;
        list.set(teamIndex, list.get(teamIndex).withMode(next));
        if (CrowdTeams.valid(list)) {
            owner.teams = List.copyOf(list);
            if (modeBtn != null) modeBtn.setLabel(JurisdictionScreen.modeLabelPublic(next));
            ToolSounds.step(true);
            notifyChanged();
        }
    }

    private void setPopulation(Integer copies, Integer size) {
        if (isPresetMode()) {
            var p = currentPreset();
            if (p == null) return;
            int c = copies == null ? p.copies() : Math.clamp(copies, 1, CrowdTeams.MAX_COPIES);
            int s = size == null ? p.size() : Math.clamp(size, 1, CrowdTeams.MAX_MEMBERS);
            SquadPresets.saveEdited(new SquadPresets.Preset(
                    p.id(), p.name(), p.mode(), c, s, p.spacing(), p.mobs(), p.equipment(), p.mount()));
            ToolSounds.step(true);
            notifyChanged();
            return;
        }
        if (owner == null || !ClientCrowdStore.planningReady()) return;
        var list = new ArrayList<>(CrowdTeams.of(owner));
        if (teamIndex < 0 || teamIndex >= list.size()) return;
        var cur = list.get(teamIndex);
        CrowdTeams.Team next;
        if (cur.byObject()) {
            int c = copies == null ? cur.copiesCount() : Math.clamp(copies, 1, CrowdTeams.MAX_COPIES);
            int s = size == null ? cur.sizePerCopy() : Math.clamp(size, 1, CrowdTeams.MAX_MEMBERS);
            next = cur.withPopulation(c, s);
        } else {
            int s = size == null ? cur.members() : Math.clamp(size, 1, CrowdTeams.MAX_MEMBERS);
            next = new CrowdTeams.Team(cur.mode(), s);
        }
        list.set(teamIndex, next);
        if (CrowdTeams.valid(list)) {
            owner.teams = List.copyOf(list);
            ToolSounds.step(true);
            notifyChanged();
        }
    }

    private void setSpacing(double value) {
        double clamped = Math.round(Math.clamp(value, CrowdTeams.MIN_SPACING, CrowdTeams.MAX_SPACING) * 100.0) / 100.0;
        if (isPresetMode()) {
            var p = currentPreset();
            if (p == null) return;
            SquadPresets.saveEdited(new SquadPresets.Preset(
                    p.id(), p.name(), p.mode(), p.copies(), p.size(), clamped, p.mobs(), p.equipment(), p.mount()));
            notifyChanged();
            return;
        }
        if (owner == null || !ClientCrowdStore.planningReady()) return;
        var list = new ArrayList<>(CrowdTeams.of(owner));
        if (teamIndex < 0 || teamIndex >= list.size()) return;
        var cur = list.get(teamIndex);
        if (!cur.byObject()) return;
        list.set(teamIndex, cur.withSpacing(clamped));
        if (CrowdTeams.valid(list)) {
            owner.teams = List.copyOf(list);
            notifyChanged();
        }
    }

    /** Reuses Object Editor's native SkinPackScreen (which includes YsmPackScreen & 3D PackPreview). */
    private void openSkinPicker() {
        flushNameEdit();
        if (minecraft == null) return;
        ToolSounds.gear();
        String gid = owner != null ? owner.id : (presetId != null ? presetId : "squad");
        minecraft.setScreen(new SkinPackScreen(this, gid, this::onPickedModel));
    }

    private void onPickedModel(String mobId, String displayName) {
        if (mobId == null || mobId.isBlank()) return;
        if (isPresetMode()) {
            var p = currentPreset();
            if (p == null) return;
            var mobs = new ArrayList<>(p.mobs());
            mobs.add(new SquadPresets.MobSpec(mobId, 1.0, "", displayName == null ? "" : displayName,
                    null, CrowdTeams.CombatRole.MELEE, null));
            SquadPresets.saveEdited(new SquadPresets.Preset(
                    p.id(), p.name(), p.mode(), p.copies(), p.size(), p.spacing(), mobs, p.equipment(), p.mount()));
            failedPreviewUnits.clear();
            ToolSounds.commit();
            notifyChanged();
            rebuildCards();
            return;
        }
        if (owner == null || !ClientCrowdStore.planningReady()) return;
        if (JurisdictionZones.applyModelToSquad(owner, teamIndex, mobId, "", displayName, false)) {
            failedPreviewUnits.clear();
            ToolSounds.commit();
            notifyChanged();
            rebuildCards();
        }
    }

    /** Reuses Object Editor's native EditTool crosshair world entity picker! */
    private void beginWorldEntityPick() {
        if (isPresetMode() || owner == null || !ClientCrowdStore.planningReady() || minecraft == null) return;
        flushNameEdit();
        if (CrowdRoster.isWhiteAppearance(owner)) owner.appearance = "entity";
        EditTool.selectDiffuser(owner);
        EditTool.pickTargetId = owner.id;
        EditTool.groundMode = false;
        EditTool.selectMode = true;
        final CrowdData.Emitter targetOwner = owner;
        final int targetTeamIdx = teamIndex;
        final Screen returnParent = parent;
        final Runnable cb = onChanged;
        ObjectEntries.squadPickHook = (pickedOwner, addedMob) -> {
            if (pickedOwner != targetOwner || addedMob == null) return;
            ObjectEntries.squadPickHook = null;
            EditTool.selectMode = false;
            var teams = new ArrayList<>(CrowdTeams.of(targetOwner));
            if (targetTeamIdx >= 0 && targetTeamIdx < teams.size()) {
                var cur = teams.get(targetTeamIdx);
                var key = CrowdTeams.ObjectKey.of(addedMob);
                if (cur.byObject() && !cur.objects().contains(key)) {
                    var updated = CrowdTeams.addObjects(teams, cur, Set.of(key));
                    if (CrowdTeams.valid(updated)) {
                        targetOwner.teams = updated;
                    }
                }
            }
            CrowdData.save();
            WorldSystem.invalidate();
            if (cb != null) cb.run();
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> mc.setScreen(SquadCardScreen.forLiveSquad(returnParent, targetOwner, targetTeamIdx, cb)));
        };
        ToolHud.notify(tr("squad_card.pick_world_hud"));
        minecraft.setScreen(null);
    }

    private void addDefaultUnit() {
        if (!isPresetMode()) return;
        var p = currentPreset();
        if (p == null) return;
        boolean nextAlex = p.mobs().size() % 2 == 1;
        onPickedModel(nextAlex ? "bustling:alex" : "bustling:steve", nextAlex ? "Alex" : "Steve");
    }

    private void openMount() {
        if (isPresetMode() || owner == null || minecraft == null || !ClientCrowdStore.planningReady()) return;
        var t = liveTeam();
        if (t == null) return;
        flushNameEdit();
        ToolSounds.gear();
        minecraft.setScreen(new CrowdMountScreen(this, owner, t, currentSquadName()));
    }

    private void openSaveAsPreset() {
        if (isPresetMode() || owner == null || minecraft == null || !ClientCrowdStore.planningReady()) return;
        var t = liveTeam();
        if (t == null) return;
        flushNameEdit();
        ToolSounds.gear();
        minecraft.setScreen(SquadPresetScreen.openSave(this, owner, t, currentSquadName(),
                () -> showNotice(tr("preset.saved_short"), 0xff6ee7b7)));
    }

    private void applyCurrentPresetToTarget() {
        if (!isPresetMode() || applyTarget == null || !ClientCrowdStore.planningReady()) return;
        flushNameEdit();
        var p = currentPreset();
        if (p == null) return;
        if (SquadPresets.applyTo(p, applyTarget)) {
            CrowdData.save();
            WorldSystem.invalidate();
            ToolSounds.commit();
            if (onChanged != null) onChanged.run();
            showNotice(tr("preset.applied_district"), 0xff6ee7b7);
            if (minecraft != null) minecraft.setScreen(parent);
        } else {
            ToolSounds.step(false);
            showNotice(tr("jurisdiction.force_drop_full"), 0xfffda4af);
        }
    }

    private void openUnitEquipment(UnitCard card) {
        if (card == null || minecraft == null) return;
        flushNameEdit();
        ToolSounds.gear();
        final int uIdx = card.unitIndex;
        if (isPresetMode()) {
            minecraft.setScreen(new UnitEquipmentScreen(this, card.name, card.previewMob, "preset:" + presetId + ":" + uIdx,
                    () -> {
                        var p = currentPreset();
                        if (p == null || uIdx < 0 || uIdx >= p.mobs().size()) return null;
                        var m = p.mobs().get(uIdx);
                        return m.equipment() != null ? m.equipment() : p.equipment();
                    },
                    nextProfile -> {
                        var p = currentPreset();
                        if (p == null || uIdx < 0 || uIdx >= p.mobs().size()) return;
                        var mobs = new ArrayList<>(p.mobs());
                        var old = mobs.get(uIdx);
                        mobs.set(uIdx, new SquadPresets.MobSpec(old.id(), old.weight(), old.nbt(), old.name(),
                                old.share(), old.role(), nextProfile));
                        SquadPresets.saveEdited(new SquadPresets.Preset(
                                p.id(), p.name(), p.mode(), p.copies(), p.size(), p.spacing(), mobs, null, p.mount()));
                        notifyChanged();
                    }));
            return;
        }
        if (owner == null || !ClientCrowdStore.planningReady()) return;
        minecraft.setScreen(new UnitEquipmentScreen(this, card.name, card.previewMob, owner.id + ":" + uIdx,
                () -> {
                    var t = liveTeam();
                    return t == null ? null : t.effectiveUnitEquipment(uIdx);
                },
                nextProfile -> {
                    if (JurisdictionZones.setSquadUnitEquipment(owner, teamIndex, uIdx, nextProfile)) {
                        notifyChanged();
                    }
                }));
    }

    private void cycleUnitRole(UnitCard card) {
        if (card == null) return;
        CrowdTeams.CombatRole next = card.role.next(); // Exact requested order: MELEE -> RANGED -> FLEE -> MELEE
        if (isPresetMode()) {
            var p = currentPreset();
            if (p == null || card.unitIndex < 0 || card.unitIndex >= p.mobs().size()) return;
            var mobs = new ArrayList<>(p.mobs());
            var old = mobs.get(card.unitIndex);
            mobs.set(card.unitIndex, new SquadPresets.MobSpec(old.id(), old.weight(), old.nbt(), old.name(),
                    old.share(), next, old.equipment()));
            SquadPresets.saveEdited(new SquadPresets.Preset(
                    p.id(), p.name(), p.mode(), p.copies(), p.size(), p.spacing(), mobs, p.equipment(), p.mount()));
            ToolSounds.step(true);
            notifyChanged();
            rebuildCards();
            return;
        }
        if (owner == null || !ClientCrowdStore.planningReady()) return;
        if (JurisdictionZones.setSquadUnitRole(owner, teamIndex, card.unitIndex, next)) {
            ToolSounds.step(true);
            notifyChanged();
            rebuildCards();
        }
    }

    private void removeUnit(UnitCard card) {
        if (card == null || !card.canRemove) return;
        if (isPresetMode()) {
            var p = currentPreset();
            if (p == null || p.mobs().size() <= 1 || card.unitIndex < 0 || card.unitIndex >= p.mobs().size()) return;
            var mobs = new ArrayList<>(p.mobs());
            mobs.remove(card.unitIndex);
            SquadPresets.saveEdited(new SquadPresets.Preset(
                    p.id(), p.name(), p.mode(), p.copies(), p.size(), p.spacing(), mobs, p.equipment(), p.mount()));
            failedPreviewUnits.clear();
            ToolSounds.deleted();
            notifyChanged();
            rebuildCards();
            return;
        }
        if (owner == null || !ClientCrowdStore.planningReady()) return;
        if (JurisdictionZones.removeUnitFromSquad(owner, teamIndex, card.unitIndex)) {
            failedPreviewUnits.clear();
            ToolSounds.deleted();
            notifyChanged();
            rebuildCards();
        }
    }

    private void rebuildCards() {
        cards.clear();
        List<CrowdData.Emitter.MobWeight> unitMobs = new ArrayList<>();
        List<String> unitNames = new ArrayList<>();
        List<CrowdTeams.CombatRole> unitRoles = new ArrayList<>();
        List<CrowdLoadouts.Profile> unitEquips = new ArrayList<>();

        if (isPresetMode()) {
            var p = currentPreset();
            if (p != null) {
                for (var spec : p.mobs()) {
                    var mw = new CrowdData.Emitter.MobWeight(spec.id(), spec.weight(), spec.nbt(), spec.name());
                    unitMobs.add(mw);
                    unitNames.add(EditScreen.mobName(mw));
                    var eq = spec.equipment() != null ? spec.equipment() : p.equipment();
                    unitEquips.add(eq);
                    var role = spec.role() != null ? spec.role()
                            : (CrowdLoadouts.hasRangedMainhand(eq) ? CrowdTeams.CombatRole.RANGED : CrowdTeams.CombatRole.MELEE);
                    unitRoles.add(role);
                }
            }
        } else {
            var t = liveTeam();
            if (t != null && t.byObject()) {
                var objs = t.objects();
                for (int i = 0; i < objs.size(); i++) {
                    var key = objs.get(i);
                    var mw = JurisdictionZones.resolveSquadUnit(owner, key);
                    if (mw == null) mw = new CrowdData.Emitter.MobWeight(key.id(), 1.0, "", "");
                    unitMobs.add(mw);
                    unitNames.add(EditScreen.mobName(mw));
                    var eq = t.effectiveUnitEquipment(i);
                    unitEquips.add(eq);
                    unitRoles.add(t.effectiveRole(i, CrowdLoadouts.hasRangedMainhand(eq)));
                }
            } else if (t != null) {
                var mw = new CrowdData.Emitter.MobWeight("bustling:steve", 1.0, "", "Steve");
                unitMobs.add(mw);
                unitNames.add("Steve");
                unitEquips.add(t.equipment());
                unitRoles.add(CrowdLoadouts.hasRangedMainhand(t.equipment()) ? CrowdTeams.CombatRole.RANGED : CrowdTeams.CombatRole.MELEE);
            }
        }

        int count = unitMobs.size();
        int pad = 6;
        int innerW = Math.max(80, gridW - pad * 2 - 4);
        int cols = Math.clamp((innerW + CARD_GAP) / 76, 3, 5);
        int cardW = Math.max(54, (innerW - (cols - 1) * CARD_GAP) / cols);
        int portraitH = Math.clamp((int) Math.round(cardW * 1.12), 56, 98);
        int cardH = portraitH + LABEL_H;

        int totalRows = Math.max(1, (count + cols - 1) / cols);
        contentHeight = pad * 2 + totalRows * cardH + Math.max(0, totalRows - 1) * CARD_GAP;
        int maxScroll = Math.max(0, contentHeight - gridH);
        scrollOffset = Math.clamp(scrollOffset, 0, maxScroll);

        boolean canRemove = count > 1 && (isPresetMode() || (liveTeam() != null && liveTeam().byObject()));
        int equipSz = 14, roleW = 24, roleH = 12, delSz = 12;

        for (int i = 0; i < count; i++) {
            int r = i / cols;
            int c = i % cols;
            int cx = gridX + pad + c * (cardW + CARD_GAP);
            int cy = gridY + pad + r * (cardH + CARD_GAP) - scrollOffset;
            if (cy + cardH < gridY || cy > gridY + gridH) continue;

            // Top-right corner: Single-person Equipment icon + Combat Behavior pill directly underneath
            int equipX = cx + cardW - equipSz - 3;
            int equipY = cy + 3;
            int roleX = cx + cardW - roleW - 3;
            int roleY = equipY + equipSz + 2;
            int delX = cx + 3;
            int delY = cy + 3;

            cards.add(new UnitCard(i, unitNames.get(i), unitMobs.get(i), unitRoles.get(i), unitEquips.get(i), canRemove,
                    cx, cy, cardW, cardH, portraitH,
                    equipX, equipY, equipSz,
                    roleX, roleY, roleW, roleH,
                    delX, delY, delSz));
        }

        if (mountBtn != null) {
            var t = liveTeam();
            mountBtn.setSelected(t != null && t.mount() != null);
        }
        if (modeBtn != null) {
            modeBtn.setLabel(JurisdictionScreen.modeLabelPublic(currentMode()));
        }
    }

    @Override public void tick() {
        super.tick();
        if (isPresetMode() && currentPreset() == null && minecraft != null) {
            minecraft.setScreen(parent);
            return;
        }
        if (!isPresetMode() && liveTeam() == null && minecraft != null) {
            minecraft.setScreen(parent);
            return;
        }
        if (nameDirty && nameSaveAtMs > 0L && System.currentTimeMillis() >= nameSaveAtMs) {
            flushNameEdit();
        }
    }

    @Override public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (nameBox != null && nameBox.isFocused()) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                flushNameEdit();
                nameBox.setFocused(false);
                setFocused(null);
                return true;
            }
            return nameBox.keyPressed(keyCode, scanCode, modifiers) || true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        for (var child : children()) {
            if (child instanceof UiValue v && v.visible && v.active && v.isMouseOver(x, y)) {
                if (v.mouseScrolled(x, y, dx, dy)) return true;
            }
        }
        if (x >= gridX && x < gridX + gridW && y >= gridY && y < gridY + gridH) {
            int maxScroll = Math.max(0, contentHeight - gridH);
            if (maxScroll > 0) {
                scrollOffset = Math.clamp(scrollOffset - (int) Math.round(dy * 24), 0, maxScroll);
                rebuildCards();
            }
            return true;
        }
        return super.mouseScrolled(x, y, dx, dy);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && x >= gridX && x < gridX + gridW && y >= gridY && y < gridY + gridH) {
            for (var card : cards) {
                if (x < card.x || x >= card.x + card.w || y < card.y || y >= card.y + card.h) continue;
                if (x >= card.equipX && x < card.equipX + card.equipSz && y >= card.equipY && y < card.equipY + card.equipSz) {
                    openUnitEquipment(card);
                    return true;
                }
                if (x >= card.roleX && x < card.roleX + card.roleW && y >= card.roleY && y < card.roleY + card.roleH) {
                    cycleUnitRole(card);
                    return true;
                }
                if (card.canRemove && x >= card.delX && x < card.delX + card.delSz && y >= card.delY && y < card.delY + card.delSz) {
                    removeUnit(card);
                    return true;
                }
                // Clicking anywhere else on a card opens its single-person equipment quickly too!
                openUnitEquipment(card);
                return true;
            }
        }
        return false;
    }

    @Override protected void drawContent(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        rebuildCards();
        g.fill(gridX, gridY, gridX + gridW, gridY + gridH, 0xff161a20);
        g.renderOutline(gridX, gridY, gridW, gridH, 0xff293443);

        long now = System.currentTimeMillis();
        String seed = owner != null ? owner.id : ("preset:" + presetId);

        g.enableScissor(gridX + 1, gridY + 1, gridX + gridW - 1, gridY + gridH - 1);
        try {
            if (cards.isEmpty()) {
                g.drawCenteredString(font, tr("squad_card.empty"), gridX + gridW / 2, gridY + gridH / 2 - 4, UiTheme.muted);
            } else {
                for (var card : cards) {
                    boolean cardHov = mouseX >= card.x && mouseX < card.x + card.w && mouseY >= card.y && mouseY < card.y + card.h;
                    int roleOutline = roleBorderColor(card.role, cardHov);
                    int cardBg = cardHov ? 0xff252b34 : 0xff1d222a;
                    int portraitBg = cardHov ? 0xff2f3742 : 0xff252c35;

                    // Outer card frame + portrait backdrop (Image 1 aesthetic)
                    g.fill(card.x, card.y, card.x + card.w, card.y + card.h, cardBg);
                    g.fill(card.x + 1, card.y + 1, card.x + card.w - 1, card.y + card.portraitH, portraitBg);
                    g.renderOutline(card.x, card.y, card.w, card.portraitH + 1, roleOutline);

                    // Live 3D Character Portrait WITH currently equipped single-person gear!
                    if (!failedPreviewUnits.contains(card.unitIndex)) {
                        int px0 = Math.max(gridX + 1, card.x + 2);
                        int py0 = Math.max(gridY + 1, card.y + 2);
                        int px1 = Math.min(gridX + gridW - 1, card.x + card.w - 2);
                        int py1 = Math.min(gridY + gridH - 1, card.y + card.portraitH - 1);
                        if (px1 > px0 && py1 > py0) {
                            g.flush();
                            try (var clip = UiScissor.push(g, px0, py0, px1 - px0, py1 - py0)) {
                                float spin = 24f + ((now + card.unitIndex * 900L) % 9000L) * (360f / 9000f);
                                double cx = card.x + card.w / 2.0;
                                double floor = card.y + card.portraitH - 5.0;
                                boolean ok = UnitEquipmentScreen.renderUnitModel(
                                        g, card.previewMob, seed, "squad-card-ysm", card.unitIndex,
                                        card.equipment, cx, floor, card.w - 4, card.portraitH - 4, spin, now);
                                if (!ok) failedPreviewUnits.add(card.unitIndex);
                            } catch (RuntimeException | LinkageError err) {
                                failedPreviewUnits.add(card.unitIndex);
                            }
                        }
                    } else {
                        g.drawCenteredString(font, tr("edit.no_preview"), card.x + card.w / 2, card.y + card.portraitH / 2 - 4, UiTheme.dim);
                    }

                    // Top-Right #1: Single-Person Equipment icon button (lit gold when equipped)
                    boolean hasGear = CrowdLoadouts.hasAnyItem(card.equipment);
                    boolean eqHov = mouseX >= card.equipX && mouseX < card.equipX + card.equipSz
                            && mouseY >= card.equipY && mouseY < card.equipY + card.equipSz;
                    int eqBg = eqHov ? 0xe83b4f68 : hasGear ? 0xd83d2c12 : 0xc8141c26;
                    g.fill(card.equipX, card.equipY, card.equipX + card.equipSz, card.equipY + card.equipSz, eqBg);
                    g.renderOutline(card.equipX, card.equipY, card.equipSz, card.equipSz, hasGear ? 0xfff59e0b : 0xff475569);
                    UiKit.icon(g, UiIcons.EQUIPMENT, card.equipX + 1, card.equipY + 1, hasGear ? 0xfde68a : 0x94a3b8);

                    // Top-Right #2: Per-Unit Behavior badge (近战 -> 远程 -> 逃避)
                    boolean roleHov = mouseX >= card.roleX && mouseX < card.roleX + card.roleW
                            && mouseY >= card.roleY && mouseY < card.roleY + card.roleH;
                    g.fill(card.roleX, card.roleY, card.roleX + card.roleW, card.roleY + card.roleH,
                            JurisdictionScreen.combatRoleBg(card.role, roleHov));
                    String rLbl = JurisdictionScreen.combatRoleLabel(card.role);
                    g.drawString(font, rLbl, card.roleX + (card.roleW - font.width(rLbl)) / 2, card.roleY + 2,
                            JurisdictionScreen.combatRoleFg(card.role), false);

                    // Top-Left (hover only): Remove unit button
                    if (card.canRemove && cardHov) {
                        boolean delHov = mouseX >= card.delX && mouseX < card.delX + card.delSz
                                && mouseY >= card.delY && mouseY < card.delY + card.delSz;
                        g.fill(card.delX, card.delY, card.delX + card.delSz, card.delY + card.delSz,
                                delHov ? 0xe87f1d1d : 0xc01e1b22);
                        g.drawString(font, "×", card.delX + (card.delSz - font.width("×")) / 2, card.delY + 2, 0xfffca5a5, false);
                    }

                    // Bottom centered unit name strip (Image 1 style)
                    String label = UiKit.ellipsis(font, card.name, card.w - 6);
                    int nameColor = cardHov ? 0xfffef08a : 0xffe2e8f0;
                    g.drawString(font, label, card.x + (card.w - font.width(label)) / 2,
                            card.y + card.portraitH + (LABEL_H - 8) / 2, nameColor, false);
                }
            }
        } finally {
            g.disableScissor();
        }

        // Scrollbar
        int maxScroll = Math.max(0, contentHeight - gridH);
        if (maxScroll > 0) {
            int trackH = Math.max(12, gridH - 4);
            int thumbH = Math.max(18, (int) ((long) trackH * gridH / Math.max(1, contentHeight)));
            int thumbY = gridY + 2 + (int) ((long) (trackH - thumbH) * scrollOffset / maxScroll);
            g.fill(gridX + gridW - 3, thumbY, gridX + gridW - 1, thumbY + thumbH, 0xaa000000 | accent);
        }

        if (!notice.isEmpty() && System.currentTimeMillis() < noticeUntilMs) {
            int nw = font.width(notice);
            int nx = gridX + (gridW - nw) / 2;
            int ny = gridY + gridH - 16;
            g.fill(nx - 6, ny - 2, nx + nw + 6, ny + 11, 0xe8101a26);
            g.drawString(font, notice, nx, ny + 1, noticeColor, false);
        }
    }

    private static int roleBorderColor(CrowdTeams.CombatRole role, boolean hovered) {
        if (hovered) return 0xfffbbf24;
        if (role == CrowdTeams.CombatRole.RANGED) return 0xff3b82f6;
        if (role == CrowdTeams.CombatRole.FLEE) return 0xff9333ea;
        return 0xff64748b;
    }

    @Override protected void drawTooltips(GuiGraphics g, int mouseX, int mouseY) {
        if (mouseX >= gridX && mouseX < gridX + gridW && mouseY >= gridY && mouseY < gridY + gridH) {
            for (var card : cards) {
                if (mouseX < card.x || mouseX >= card.x + card.w || mouseY < card.y || mouseY >= card.y + card.h) continue;
                if (mouseX >= card.equipX && mouseX < card.equipX + card.equipSz
                        && mouseY >= card.equipY && mouseY < card.equipY + card.equipSz) {
                    UiKit.tooltip(g, tr("squad_card.equip_tip"), mouseX, mouseY);
                    return;
                }
                if (mouseX >= card.roleX && mouseX < card.roleX + card.roleW
                        && mouseY >= card.roleY && mouseY < card.roleY + card.roleH) {
                    String tip = switch (card.role) {
                        case MELEE -> tr("combat_role.melee_tip");
                        case RANGED -> tr("combat_role.ranged_tip");
                        case FLEE -> tr("combat_role.flee_tip");
                    };
                    UiKit.tooltip(g, tip, mouseX, mouseY);
                    return;
                }
                if (card.canRemove && mouseX >= card.delX && mouseX < card.delX + card.delSz
                        && mouseY >= card.delY && mouseY < card.delY + card.delSz) {
                    UiKit.tooltip(g, tr("jurisdiction.tip_remove_unit"), mouseX, mouseY);
                    return;
                }
            }
        }
        super.drawTooltips(g, mouseX, mouseY);
    }
}
