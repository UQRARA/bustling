package dev.bustling;

import dev.bustling.CrowdTeams.CombatRole;
import dev.bustling.CrowdTeams.Mode;
import dev.bustling.CrowdTeams.ObjectKey;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/**
 * Unified 3D card editor for both live squads (layout or district) and saved squad presets.
 * Clean card selection + double-click equipment + Delete key removal + right-click menus (zero icon/notice overlap).
 */
final class SquadCardScreen extends UiScreen {
    private static final int CARD_GAP = 6;
    private static final int LABEL_H = 15;
    private static final long DOUBLE_CLICK_MS = 350L;

    final Screen parent;
    final CrowdData.Emitter owner;
    final int teamIndex;
    final String presetId;
    final CrowdData.Emitter applyTarget;
    final Runnable onChanged;

    EditBox nameBox;
    UiButton modeBtn;
    UiButton mountBtn;
    UiButton primaryActionBtn;
    UiValue copiesVal;
    UiValue sizeVal;
    UiValue spacingVal;

    boolean syncingName;
    boolean nameDirty;
    long nameSaveAtMs;

    int headerY, headerH;
    int sideX, sideW;
    int gridX, gridY, gridW, gridH;
    int footY;
    int scrollOffset;
    int contentHeight;

    int selectedUnit = -1;
    int lastClickedUnit = -1;
    long lastClickMs;

    final List<UnitCard> cards = new ArrayList<>();
    final Set<Integer> failedPreviewUnits = new HashSet<>();
    final Map<Integer, Long> previewRetryAt = new HashMap<>();

    String notice = "";
    int noticeColor = 0x62C88E;
    long noticeUntilMs;

    ContextMenu ctxMenu;

    record ContextAction(String label, int icon, boolean danger, Runnable run) {}

    record ContextMenu(int x, int y, int w, int rowH, List<ContextAction> actions) {
        int height() { return actions.size() * rowH + 4; }
    }

    static record UnitCard(
            int unitIndex, String name, CrowdData.Emitter.MobWeight previewMob,
            CombatRole role, CrowdLoadouts.Profile equipment, boolean canRemove,
            int x, int y, int w, int h, int portraitH,
            int equipX, int equipY, int equipSz,
            int roleX, int roleY, int roleW, int roleH) {}

    private SquadCardScreen(Screen parent, CrowdData.Emitter owner, int teamIndex,
                            String presetId, CrowdData.Emitter applyTarget, Runnable onChanged) {
        super(Texts.tr(presetId != null ? "squad_card.title_preset" : "squad_card.title"));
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

    boolean isPresetMode() { return this.presetId != null; }
    boolean hasContextMenu() { return this.ctxMenu != null; }

    CrowdTeams.Team liveTeam() {
        if (this.owner == null) return null;
        List<CrowdTeams.Team> list = CrowdTeams.of(this.owner);
        return this.teamIndex >= 0 && this.teamIndex < list.size() ? list.get(this.teamIndex) : null;
    }

    SquadPresets.Preset currentPreset() {
        return this.presetId == null ? null : SquadPresets.findById(this.presetId);
    }

    String currentSquadName() {
        if (this.isPresetMode()) {
            SquadPresets.Preset p = this.currentPreset();
            return p == null ? "" : p.name();
        }
        CrowdTeams.Team t = this.liveTeam();
        if (t == null) return "";
        if (t.byObject()) {
            return t.id() != null && !t.id().isBlank()
                    ? t.id() : Texts.tr("team.default_id", CrowdTeams.numberOf(CrowdTeams.of(this.owner), t));
        }
        return Texts.tr("team.default_id", this.teamIndex + 1);
    }

    Mode currentMode() {
        if (this.isPresetMode()) {
            SquadPresets.Preset p = this.currentPreset();
            return p != null && p.mode() != null ? p.mode() : Mode.COLUMN;
        }
        CrowdTeams.Team t = this.liveTeam();
        return t != null && t.mode() != null ? t.mode() : Mode.COLUMN;
    }

    @Override protected Screen parentScreen() { return this.parent; }
    @Override protected int nominalWidth() { return 444; }
    @Override protected int nominalHeight() { return 284; }
    @Override protected int accentColor() { return this.isPresetMode() ? 0x34D399 : 0xF59E0B; }
    @Override protected int titleIcon() { return UiIcons.STAT_PEOPLE; }
    @Override protected boolean showReset() { return false; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected String backgroundMode() { return "edit"; }

    @Override protected String titleText() {
        String name = this.currentSquadName();
        String base = Texts.tr(this.isPresetMode() ? "squad_card.title_preset" : "squad_card.title");
        return name.isEmpty() ? base : base + "  ·  " + name;
    }

    @Override public void removed() {
        this.flushNameEdit();
        YsmClientModels.releasePreview("squad-card-ysm");
        super.removed();
    }

    @Override protected void buildWidgets() {
        this.ctxMenu = null;
        UiRect area = this.bodyRect;
        this.headerY = area.y();
        this.headerH = 40;
        this.sideW = Math.min(82, Math.max(58, area.w() / 5));
        int leftW = area.w() - this.sideW - UiMetrics.GAP;
        this.sideX = area.x() + leftW + UiMetrics.GAP;

        // Top config bar inside left card: Name | Mode | Copies | Size | Spacing (all unified 16px ROW_H_COMPACT)
        int gap = UiMetrics.GAP_TIGHT;
        int pad = UiMetrics.PAD_COMPACT;
        int ctrlH = UiMetrics.ROW_H_COMPACT;
        int modeW = 46;
        int copW = 36;
        int sizeW = 36;
        int spcW = 42;
        int rightBlock = modeW + copW + sizeW + spcW + gap * 4;
        int nameW = Math.max(52, leftW - pad * 2 - rightBlock);
        int ctrlY = this.headerY + 18;

        this.nameBox = addRenderableWidget(new DeskInput(this.font, area.x() + pad, ctrlY, nameW, ctrlH,
                Component.literal(Texts.tr("team.id"))));
        this.nameBox.setMaxLength(32);
        this.syncingName = true;
        try {
            this.nameBox.setValue(this.currentSquadName());
        } finally {
            this.syncingName = false;
        }
        this.nameBox.setResponder(text -> {
            if (!this.syncingName) {
                this.nameDirty = true;
                this.nameSaveAtMs = System.currentTimeMillis() + 400L;
            }
        });
        Desk.fieldAt(this.nameBox, area.x() + pad, ctrlY, nameW, ctrlH, true);

        int cx = area.x() + pad + nameW + gap;
        this.modeBtn = addRenderableWidget(new UiButton(cx, ctrlY, modeW, ctrlH,
                JurisdictionScreen.modeLabelPublic(this.currentMode()), -1, UiButton.Style.BUTTON, this::cycleMode)
                .accent(this.accent).tip(Texts.tr("jurisdiction.tip_cycle_mode")));
        cx += modeW + gap;
        this.copiesVal = addRenderableWidget(new UiValue(cx, ctrlY, copW, ctrlH, 1.0, 32.0, 1.0,
                this::currentCopies, v -> this.setPopulation((int) Math.round(v), null), 0, true)
                .tip(Texts.tr("team.copies")));
        cx += copW + gap;
        this.sizeVal = addRenderableWidget(new UiValue(cx, ctrlY, sizeW, ctrlH, 1.0, 16.0, 1.0,
                this::currentSize, v -> this.setPopulation(null, (int) Math.round(v)), 0, true)
                .tip(Texts.tr("jurisdiction.tip_squad_size_input")));
        cx += sizeW + gap;
        this.spacingVal = addRenderableWidget(new UiValue(cx, ctrlY, spcW, ctrlH, 0.2, 3.0, 0.05,
                this::currentSpacing, this::setSpacing, 2, true)
                .tip(Texts.tr("tool.spacing_tip")));

        // Bottom action bar + dedicated status line (NO overlapping bottom floating notices!)
        int btnH = UiMetrics.ROW_H;
        int statusH = 12;
        this.footY = area.bottom() - btnH;
        int gridBottom = this.footY - statusH - UiMetrics.GAP_TIGHT;
        this.gridX = area.x();
        this.gridY = this.headerY + this.headerH + UiMetrics.GAP;
        this.gridW = area.w();
        this.gridH = Math.max(64, gridBottom - this.gridY);

        this.mountBtn = null;
        this.primaryActionBtn = null;

        // D2: "+默认模型" moved into right-click empty-grid menu; keep bottom action bar clean & uncrowded
        if (this.isPresetMode()) {
            boolean canApply = this.applyTarget != null;
            int count = canApply ? 3 : 2;
            int bw = (area.w() - gap * (count - 1)) / count;
            int bx = area.x();
            addRenderableWidget(new UiButton(bx, this.footY, bw, btnH,
                    Texts.tr("squad_card.add_skin_ysm"), UiIcons.APPEARANCE_SKIN, UiButton.Style.BUTTON, this::openSkinPicker)
                    .accent(Desk.sea()).tip(Texts.tr("squad_card.add_skin_ysm_tip")));
            bx += bw + gap;
            this.mountBtn = addRenderableWidget(new UiButton(bx, this.footY, canApply ? bw : (area.right() - bx), btnH,
                    Texts.tr("mount.button"), UiIcons.MODE_WALK, UiButton.Style.BUTTON, this::openMount)
                    .accent(0xCBB179).tip(Texts.tr("mount.button_tip")));
            bx += bw + gap;
            if (canApply) {
                this.primaryActionBtn = addRenderableWidget(new UiButton(bx, this.footY, area.right() - bx, btnH,
                        Texts.tr("preset.apply_btn"), UiIcons.UI_CHECK, UiButton.Style.BUTTON, this::applyCurrentPresetToTarget)
                        .accent(Desk.brass()));
            }
        } else {
            int count = 4;
            int bw = (area.w() - gap * (count - 1)) / count;
            int bx = area.x();
            addRenderableWidget(new UiButton(bx, this.footY, bw, btnH,
                    Texts.tr("squad_card.add_skin_ysm"), UiIcons.APPEARANCE_SKIN, UiButton.Style.BUTTON, this::openSkinPicker)
                    .accent(Desk.sea()).tip(Texts.tr("squad_card.add_skin_ysm_tip")));
            bx += bw + gap;
            addRenderableWidget(new UiButton(bx, this.footY, bw, btnH,
                    Texts.tr("squad_card.pick_world"), UiIcons.ACT_PICK, UiButton.Style.BUTTON, this::beginWorldEntityPick)
                    .accent(Desk.green()).tip(Texts.tr("squad_card.pick_world_tip")));
            bx += bw + gap;
            this.mountBtn = addRenderableWidget(new UiButton(bx, this.footY, bw, btnH,
                    Texts.tr("mount.button"), UiIcons.MODE_WALK, UiButton.Style.BUTTON, this::openMount)
                    .accent(0xCBB179).tip(Texts.tr("mount.button_tip")));
            bx += bw + gap;
            this.primaryActionBtn = addRenderableWidget(new UiButton(bx, this.footY, area.right() - bx, btnH,
                    Texts.tr("preset.save_short"), UiIcons.EQUIPMENT, UiButton.Style.BUTTON, this::openSaveAsPreset)
                    .accent(Desk.brass()).tip(Texts.tr("preset.save_group_tip")));
        }

        this.rebuildCards();
    }

    void showNotice(String text, int color) {
        this.notice = text == null ? "" : text;
        this.noticeColor = color;
        this.noticeUntilMs = System.currentTimeMillis() + 2600L;
    }

    void notifyChanged() {
        CrowdPresence.markInteractiveEdit();
        if (!this.isPresetMode()) {
            CrowdData.save();
            WorldSystem.invalidate();
        }
        if (this.onChanged != null) this.onChanged.run();
    }

    double currentCopies() {
        if (this.isPresetMode()) {
            SquadPresets.Preset p = this.currentPreset();
            return p == null ? 1.0 : p.copies();
        }
        CrowdTeams.Team t = this.liveTeam();
        return t != null && t.byObject() ? t.copiesCount() : 1.0;
    }

    double currentSize() {
        if (this.isPresetMode()) {
            SquadPresets.Preset p = this.currentPreset();
            return p == null ? 4.0 : p.size();
        }
        CrowdTeams.Team t = this.liveTeam();
        return t == null ? 1.0 : (t.byObject() ? t.sizePerCopy() : t.members());
    }

    double currentSpacing() {
        if (!this.isPresetMode()) {
            CrowdTeams.Team t = this.liveTeam();
            double base = this.owner == null ? 1.0 : Compat1201.clamp(this.owner.spacing, 0.2, 3.0);
            return t == null ? base : t.effectiveSpacing(base);
        }
        SquadPresets.Preset p = this.currentPreset();
        return p != null && p.spacing() != null ? p.spacing() : 1.0;
    }

    void flushNameEdit() {
        if (!this.nameDirty || this.nameBox == null) return;
        this.nameDirty = false;
        this.nameSaveAtMs = 0L;
        String clean = SquadPresets.cleanName(this.nameBox.getValue());
        if (clean.isEmpty()) return;
        if (this.isPresetMode()) {
            SquadPresets.Preset p = this.currentPreset();
            if (p != null && !clean.equals(p.name())) {
                SquadPresets.saveEdited(new SquadPresets.Preset(p.id(), clean, p.mode(), p.copies(), p.size(), p.spacing(), p.mobs(), p.equipment(), p.mount()));
                this.notifyChanged();
            }
        } else if (this.owner != null && ClientCrowdStore.planningReady()) {
            List<CrowdTeams.Team> list = new ArrayList<>(CrowdTeams.of(this.owner));
            if (this.teamIndex >= 0 && this.teamIndex < list.size()) {
                CrowdTeams.Team t = list.get(this.teamIndex);
                if (t.byObject()) {
                    String def = Texts.tr("team.default_id", CrowdTeams.numberOf(list, t));
                    String nextId = clean.equals(def) ? null : clean;
                    if (!Objects.equals(nextId, t.id())) {
                        list.set(this.teamIndex, t.withId(nextId));
                        if (CrowdTeams.valid(list)) {
                            this.owner.teams = List.copyOf(list);
                            this.notifyChanged();
                        }
                    }
                }
            }
        }
    }

    private void cycleMode() {
        Mode[] all = Mode.values();
        Mode next = all[(this.currentMode().ordinal() + 1) % all.length];
        if (!this.isPresetMode() && JurisdictionZones.isJurisdiction(this.owner) && next == Mode.WANDER) {
            next = Mode.COLUMN;
        }
        if (this.isPresetMode()) {
            SquadPresets.Preset p = this.currentPreset();
            if (p != null) {
                SquadPresets.saveEdited(new SquadPresets.Preset(p.id(), p.name(), next, p.copies(), p.size(), p.spacing(), p.mobs(), p.equipment(), p.mount()));
                if (this.modeBtn != null) this.modeBtn.setLabel(JurisdictionScreen.modeLabelPublic(next));
                ToolSounds.step(true);
                this.notifyChanged();
            }
        } else if (this.owner != null && ClientCrowdStore.planningReady()) {
            List<CrowdTeams.Team> list = new ArrayList<>(CrowdTeams.of(this.owner));
            if (this.teamIndex >= 0 && this.teamIndex < list.size()) {
                list.set(this.teamIndex, list.get(this.teamIndex).withMode(next));
                if (CrowdTeams.valid(list)) {
                    this.owner.teams = List.copyOf(list);
                    if (this.modeBtn != null) this.modeBtn.setLabel(JurisdictionScreen.modeLabelPublic(next));
                    ToolSounds.step(true);
                    this.notifyChanged();
                }
            }
        }
    }

    private void setPopulation(Integer copies, Integer size) {
        if (this.isPresetMode()) {
            SquadPresets.Preset p = this.currentPreset();
            if (p != null) {
                int c = copies == null ? p.copies() : Compat1201.clamp(copies, 1, 32);
                int s = size == null ? p.size() : Compat1201.clamp(size, 1, 16);
                SquadPresets.saveEdited(new SquadPresets.Preset(p.id(), p.name(), p.mode(), c, s, p.spacing(), p.mobs(), p.equipment(), p.mount()));
                ToolSounds.step(true);
                this.notifyChanged();
            }
        } else if (this.owner != null && ClientCrowdStore.planningReady()) {
            List<CrowdTeams.Team> list = new ArrayList<>(CrowdTeams.of(this.owner));
            if (this.teamIndex >= 0 && this.teamIndex < list.size()) {
                CrowdTeams.Team t = list.get(this.teamIndex);
                CrowdTeams.Team updated = t.byObject()
                        ? t.withPopulation(copies == null ? t.copiesCount() : Compat1201.clamp(copies, 1, 32),
                                size == null ? t.sizePerCopy() : Compat1201.clamp(size, 1, 16))
                        : new CrowdTeams.Team(t.mode(), size == null ? t.members() : Compat1201.clamp(size, 1, 16));
                list.set(this.teamIndex, updated);
                if (CrowdTeams.valid(list)) {
                    this.owner.teams = List.copyOf(list);
                    ToolSounds.step(true);
                    this.notifyChanged();
                }
            }
        }
    }

    private void setSpacing(double raw) {
        double v = Math.round(Compat1201.clamp(raw, 0.2, 3.0) * 100.0) / 100.0;
        if (this.isPresetMode()) {
            SquadPresets.Preset p = this.currentPreset();
            if (p != null) {
                SquadPresets.saveEdited(new SquadPresets.Preset(p.id(), p.name(), p.mode(), p.copies(), p.size(), v, p.mobs(), p.equipment(), p.mount()));
                this.notifyChanged();
            }
        } else if (this.owner != null && ClientCrowdStore.planningReady()) {
            List<CrowdTeams.Team> list = new ArrayList<>(CrowdTeams.of(this.owner));
            if (this.teamIndex >= 0 && this.teamIndex < list.size()) {
                CrowdTeams.Team t = list.get(this.teamIndex);
                if (t.byObject()) {
                    list.set(this.teamIndex, t.withSpacing(v));
                    if (CrowdTeams.valid(list)) {
                        this.owner.teams = List.copyOf(list);
                        this.notifyChanged();
                    }
                }
            }
        }
    }

    private void openSkinPicker() {
        this.flushNameEdit();
        if (this.minecraft != null) {
            ToolSounds.gear();
            String id = this.owner != null ? this.owner.id : (this.presetId != null ? this.presetId : "squad");
            this.minecraft.setScreen(new SkinPackScreen(this, id, this::onPickedModel));
        }
    }

    private void onPickedModel(String id, String name) {
        if (id == null || id.isBlank()) return;
        if (this.isPresetMode()) {
            SquadPresets.Preset p = this.currentPreset();
            if (p != null) {
                List<SquadPresets.MobSpec> mobs = new ArrayList<>(p.mobs());
                mobs.add(new SquadPresets.MobSpec(id, 1.0, "", name == null ? "" : name, null, CombatRole.MELEE, null));
                SquadPresets.saveEdited(new SquadPresets.Preset(p.id(), p.name(), p.mode(), p.copies(), p.size(), p.spacing(), mobs, p.equipment(), p.mount()));
                this.selectedUnit = mobs.size() - 1;
                this.failedPreviewUnits.clear();
                ToolSounds.commit();
                this.notifyChanged();
                this.rebuildCards();
            }
        } else if (this.owner != null && ClientCrowdStore.planningReady()) {
            if (JurisdictionZones.applyModelToSquad(this.owner, this.teamIndex, id, "", name, false)) {
                CrowdTeams.Team t = this.liveTeam();
                if (t != null && t.byObject()) this.selectedUnit = Math.max(0, t.objects().size() - 1);
                this.failedPreviewUnits.clear();
                ToolSounds.commit();
                this.notifyChanged();
                this.rebuildCards();
            }
        }
    }

    private void beginWorldEntityPick() {
        if (this.isPresetMode() || this.owner == null || !ClientCrowdStore.planningReady() || this.minecraft == null) return;
        this.flushNameEdit();
        if (CrowdRoster.isWhiteAppearance(this.owner)) this.owner.appearance = "entity";
        EditTool.selectDiffuser(this.owner);
        EditTool.pickTargetId = this.owner.id;
        EditTool.groundMode = false;
        EditTool.selectMode = true;
        CrowdData.Emitter refOwner = this.owner;
        int refIdx = this.teamIndex;
        Screen refParent = this.parent;
        Runnable refChanged = this.onChanged;
        ObjectEntries.squadPickHook = (em, weight) -> {
            if (em == refOwner && weight != null) {
                ObjectEntries.squadPickHook = null;
                EditTool.selectMode = false;
                List<CrowdTeams.Team> list = new ArrayList<>(CrowdTeams.of(refOwner));
                if (refIdx >= 0 && refIdx < list.size()) {
                    CrowdTeams.Team t = list.get(refIdx);
                    ObjectKey key = ObjectKey.of(weight);
                    if (t.byObject() && !t.objects().contains(key)) {
                        List<CrowdTeams.Team> next = CrowdTeams.addObjects(list, t, Set.of(key));
                        if (CrowdTeams.valid(next)) refOwner.teams = next;
                    }
                }
                CrowdPresence.markInteractiveEdit();
                CrowdData.save();
                WorldSystem.invalidate();
                if (refChanged != null) refChanged.run();
                Minecraft mc = Minecraft.getInstance();
                mc.execute(() -> mc.setScreen(forLiveSquad(refParent, refOwner, refIdx, refChanged)));
            }
        };
        ToolHud.notify(Texts.tr("squad_card.pick_world_hud"));
        this.minecraft.setScreen(null);
    }

    private void addDefaultUnit() {
        int count = this.cards.size();
        boolean alex = (count % 2) == 1;
        this.onPickedModel(alex ? "bustling:alex" : "bustling:steve", alex ? "Alex" : "Steve");
    }

    private void openMount() {
        if (this.minecraft == null) return;
        if (this.isPresetMode()) {
            SquadPresets.Preset p = this.currentPreset();
            if (p == null) return;
            this.flushNameEdit();
            ToolSounds.gear();
            this.minecraft.setScreen(CrowdMountScreen.forPreset(this, p.id(), this.currentSquadName(), this::notifyChanged));
            return;
        }
        if (this.owner == null || !ClientCrowdStore.planningReady()) return;
        CrowdTeams.Team t = this.liveTeam();
        if (t == null) return;
        this.flushNameEdit();
        ToolSounds.gear();
        this.minecraft.setScreen(new CrowdMountScreen(this, this.owner, t, this.currentSquadName()));
    }

    private void openSaveAsPreset() {
        if (this.isPresetMode() || this.owner == null || this.minecraft == null || !ClientCrowdStore.planningReady()) return;
        CrowdTeams.Team t = this.liveTeam();
        if (t == null) return;
        this.flushNameEdit();
        ToolSounds.gear();
        this.minecraft.setScreen(SquadPresetScreen.openSave(this, this.owner, t, this.currentSquadName(),
                () -> this.showNotice(Texts.tr("preset.saved_short"), Desk.green())));
    }

    private void applyCurrentPresetToTarget() {
        if (!this.isPresetMode() || this.applyTarget == null || !ClientCrowdStore.planningReady()) return;
        this.flushNameEdit();
        SquadPresets.Preset p = this.currentPreset();
        if (p == null) return;
        if (SquadPresets.applyTo(p, this.applyTarget)) {
            CrowdPresence.markInteractiveEdit();
            CrowdData.save();
            WorldSystem.invalidate();
            ToolSounds.commit();
            if (this.onChanged != null) this.onChanged.run();
            this.showNotice(Texts.tr("preset.applied_district"), Desk.green());
            if (this.minecraft != null) this.minecraft.setScreen(this.parent);
        } else {
            ToolSounds.step(false);
            this.showNotice(Texts.tr("jurisdiction.force_drop_full"), Desk.error());
        }
    }

    private void openUnitEquipment(UnitCard card) {
        if (card == null || this.minecraft == null) return;
        this.flushNameEdit();
        ToolSounds.gear();
        int idx = card.unitIndex();
        if (this.isPresetMode()) {
            this.minecraft.setScreen(new UnitEquipmentScreen(this, card.name(), card.previewMob(), "preset:" + this.presetId + ":" + idx,
                    () -> {
                        SquadPresets.Preset p = this.currentPreset();
                        if (p != null && idx >= 0 && idx < p.mobs().size()) {
                            SquadPresets.MobSpec m = p.mobs().get(idx);
                            return m.equipment() != null ? m.equipment() : p.equipment();
                        }
                        return null;
                    },
                    profile -> {
                        SquadPresets.Preset p = this.currentPreset();
                        if (p != null && idx >= 0 && idx < p.mobs().size()) {
                            List<SquadPresets.MobSpec> mobs = new ArrayList<>(p.mobs());
                            CrowdLoadouts.Profile shared = p.equipment();
                            for (int mi = 0; mi < mobs.size(); mi++) {
                                SquadPresets.MobSpec cur = mobs.get(mi);
                                if (mi == idx) {
                                    mobs.set(mi, new SquadPresets.MobSpec(cur.id(), cur.weight(), cur.nbt(), cur.name(), cur.share(), cur.role(), profile));
                                } else if (cur.equipment() == null && shared != null) {
                                    mobs.set(mi, new SquadPresets.MobSpec(cur.id(), cur.weight(), cur.nbt(), cur.name(), cur.share(), cur.role(), shared));
                                }
                            }
                            SquadPresets.saveEdited(new SquadPresets.Preset(p.id(), p.name(), p.mode(), p.copies(), p.size(), p.spacing(), mobs, null, p.mount()));
                            this.notifyChanged();
                        }
                    }));
        } else if (this.owner != null && ClientCrowdStore.planningReady()) {
            this.minecraft.setScreen(new UnitEquipmentScreen(this, card.name(), card.previewMob(), this.owner.id + ":" + idx,
                    () -> {
                        CrowdTeams.Team t = this.liveTeam();
                        return t == null ? null : t.effectiveUnitEquipment(idx);
                    },
                    profile -> {
                        if (JurisdictionZones.setSquadUnitEquipment(this.owner, this.teamIndex, idx, profile)) {
                            this.notifyChanged();
                        }
                    }));
        }
    }

    private void cycleUnitRole(UnitCard card) {
        if (card == null) return;
        CombatRole next = card.role().next();
        if (this.isPresetMode()) {
            SquadPresets.Preset p = this.currentPreset();
            if (p != null && card.unitIndex() >= 0 && card.unitIndex() < p.mobs().size()) {
                List<SquadPresets.MobSpec> mobs = new ArrayList<>(p.mobs());
                SquadPresets.MobSpec old = mobs.get(card.unitIndex());
                mobs.set(card.unitIndex(), new SquadPresets.MobSpec(old.id(), old.weight(), old.nbt(), old.name(), old.share(), next, old.equipment()));
                SquadPresets.saveEdited(new SquadPresets.Preset(p.id(), p.name(), p.mode(), p.copies(), p.size(), p.spacing(), mobs, p.equipment(), p.mount()));
                ToolSounds.step(true);
                this.notifyChanged();
                this.rebuildCards();
            }
        } else if (this.owner != null && ClientCrowdStore.planningReady()) {
            if (JurisdictionZones.setSquadUnitRole(this.owner, this.teamIndex, card.unitIndex(), next)) {
                ToolSounds.step(true);
                this.notifyChanged();
                this.rebuildCards();
            }
        }
    }

    private void removeUnit(UnitCard card) {
        if (card == null) return;
        if (!card.canRemove()) {
            ToolSounds.step(false);
            this.showNotice(Texts.tr("squad_card.cannot_remove_last"), Desk.error());
            return;
        }
        int removedIdx = card.unitIndex();
        boolean removed = false;
        if (this.isPresetMode()) {
            SquadPresets.Preset p = this.currentPreset();
            if (p != null && p.mobs().size() > 1 && removedIdx >= 0 && removedIdx < p.mobs().size()) {
                List<SquadPresets.MobSpec> mobs = new ArrayList<>(p.mobs());
                mobs.remove(removedIdx);
                SquadPresets.saveEdited(new SquadPresets.Preset(p.id(), p.name(), p.mode(), p.copies(), p.size(), p.spacing(), mobs, p.equipment(), p.mount()));
                removed = true;
            }
        } else if (this.owner != null && ClientCrowdStore.planningReady()) {
            removed = JurisdictionZones.removeUnitFromSquad(this.owner, this.teamIndex, removedIdx);
        }
        if (removed) {
            this.failedPreviewUnits.clear();
            ToolSounds.deleted();
            this.showNotice(Texts.tr("squad_card.unit_removed", card.name()), Desk.error());
            this.notifyChanged();
            this.rebuildCards();
            if (this.cards.isEmpty()) this.selectedUnit = -1;
            else this.selectedUnit = Compat1201.clamp(removedIdx, 0, this.cards.size() - 1);
        }
    }

    private UnitCard selectedCard() {
        for (UnitCard c : this.cards) {
            if (c.unitIndex() == this.selectedUnit) return c;
        }
        return null;
    }

    private UnitCard cardAt(double mx, double my) {
        if (!Desk.hit(mx, my, this.gridX, this.gridY, this.gridW, this.gridH)) return null;
        for (UnitCard c : this.cards) {
            if (Desk.hit(mx, my, c.x(), c.y(), c.w(), c.h())) return c;
        }
        return null;
    }

    private void openCardMenu(UnitCard card, int mx, int my) {
        List<ContextAction> acts = new ArrayList<>();
        acts.add(new ContextAction(Texts.tr("squad_card.ctx_equip"), UiIcons.EQUIPMENT, false, () -> this.openUnitEquipment(card)));
        acts.add(new ContextAction(Texts.tr("squad_card.ctx_role", JurisdictionScreen.combatRoleLabel(card.role().next())),
                UiIcons.MODE_WALK, false, () -> this.cycleUnitRole(card)));
        if (card.canRemove()) {
            acts.add(new ContextAction(Texts.tr("squad_card.ctx_remove"), UiIcons.MODE_DELETE, true, () -> this.removeUnit(card)));
        }
        this.showContextMenu(acts, mx, my);
    }

    private void openEmptyGridMenu(int mx, int my) {
        List<ContextAction> acts = new ArrayList<>();
        acts.add(new ContextAction(Texts.tr("squad_card.add_skin_ysm"), UiIcons.APPEARANCE_SKIN, false, this::openSkinPicker));
        if (!this.isPresetMode()) {
            acts.add(new ContextAction(Texts.tr("squad_card.pick_world"), UiIcons.ACT_PICK, false, this::beginWorldEntityPick));
        }
        acts.add(new ContextAction(Texts.tr("squad_card.add_default"), UiIcons.STAT_PEOPLE, false, this::addDefaultUnit));
        this.showContextMenu(acts, mx, my);
    }

    private void showContextMenu(List<ContextAction> acts, int mx, int my) {
        if (acts.isEmpty()) return;
        int rowH = 16;
        int maxW = 92;
        for (ContextAction a : acts) maxW = Math.max(maxW, Desk.fw(a.label()) + 28);
        int totalH = acts.size() * rowH + 4;
        int x = Compat1201.clamp(mx, 4, Math.max(4, this.width - maxW - 4));
        int y = Compat1201.clamp(my, 4, Math.max(4, this.height - totalH - 4));
        this.ctxMenu = new ContextMenu(x, y, maxW, rowH, List.copyOf(acts));
        ToolSounds.step(true);
    }

    void rebuildCards() {
        this.cards.clear();
        List<CrowdData.Emitter.MobWeight> mobs = new ArrayList<>();
        List<String> names = new ArrayList<>();
        List<CombatRole> roles = new ArrayList<>();
        List<CrowdLoadouts.Profile> equips = new ArrayList<>();

        if (this.isPresetMode()) {
            SquadPresets.Preset p = this.currentPreset();
            if (p != null) {
                for (SquadPresets.MobSpec m : p.mobs()) {
                    String id = m.id() == null || m.id().isBlank() ? "bustling:steve" : m.id();
                    CrowdData.Emitter.MobWeight mw = new CrowdData.Emitter.MobWeight(id, m.weight(), m.nbt(), m.name());
                    mobs.add(mw);
                    names.add(m.name() != null && !m.name().isBlank() ? m.name() : friendlyMobName(mw));
                    roles.add(m.role() != null ? m.role() : CombatRole.MELEE);
                    equips.add(m.equipment() != null ? m.equipment() : p.equipment());
                }
            }
        } else {
            CrowdTeams.Team t = this.liveTeam();
            if (t != null && this.owner != null) {
                if (t.byObject()) {
                    List<ObjectKey> keys = t.objects();
                    for (int i = 0; i < keys.size(); i++) {
                        ObjectKey key = keys.get(i);
                        CrowdData.Emitter.MobWeight mw = findMobWeight(this.owner, key);
                        if (mw == null) mw = new CrowdData.Emitter.MobWeight(key.id(), 1.0, "", "");
                        CrowdLoadouts.Profile eq = t.effectiveUnitEquipment(i);
                        mobs.add(mw);
                        names.add(friendlyMobName(mw));
                        roles.add(t.effectiveRole(i, CrowdLoadouts.hasRangedMainhand(eq)));
                        equips.add(eq);
                    }
                } else {
                    CrowdData.Emitter.MobWeight mw = new CrowdData.Emitter.MobWeight("bustling:steve", 1.0, "", "Steve");
                    CrowdLoadouts.Profile eq = t.effectiveUnitEquipment(0);
                    mobs.add(mw);
                    names.add("Steve");
                    roles.add(t.effectiveRole(0, CrowdLoadouts.hasRangedMainhand(eq)));
                    equips.add(eq);
                }
            }
        }

        int n = mobs.size();
        if (this.selectedUnit >= n) this.selectedUnit = n - 1;
        if (this.selectedUnit < 0 && n > 0) this.selectedUnit = 0;

        boolean nonObjLive = !this.isPresetMode() && (this.liveTeam() == null || !this.liveTeam().byObject());
        if (this.copiesVal != null) this.copiesVal.lock(nonObjLive, Texts.tr("team.copies"));
        if (this.spacingVal != null) this.spacingVal.lock(nonObjLive, Texts.tr("tool.spacing_tip"));
        if (this.nameBox != null) this.nameBox.setEditable(!nonObjLive);

        int pad = UiMetrics.PAD_COMPACT;
        int innerW = Math.max(60, this.gridW - pad * 2 - (UiMetrics.SCROLLBAR_W + UiMetrics.SCROLLBAR_GAP));
        int cols = Compat1201.clamp(innerW / 86, 2, 5);
        int cardW = Math.max(58, (innerW - CARD_GAP * (cols - 1)) / cols);
        int cardH = Compat1201.clamp((int) Math.round(cardW * 1.18), 78, 108);
        int rowsCount = n == 0 ? 0 : (n + cols - 1) / cols;
        this.contentHeight = Math.max(1, rowsCount * (cardH + CARD_GAP) - CARD_GAP + pad * 2);
        int maxScroll = Math.max(0, this.contentHeight - this.gridH);
        this.scrollOffset = Compat1201.clamp(this.scrollOffset, 0, maxScroll);

        boolean canRemove = n > 1;
        int equipSz = 14;
        int roleH = 12;

        for (int i = 0; i < n; i++) {
            int col = i % cols;
            int row = i / cols;
            int cx = this.gridX + pad + col * (cardW + CARD_GAP);
            int cy = this.gridY + pad + row * (cardH + CARD_GAP) - this.scrollOffset;
            int portraitH = cardH - LABEL_H;
            int equipX = cx + cardW - equipSz - UiMetrics.GAP_TIGHT;
            int equipY = cy + UiMetrics.GAP_TIGHT;
            CombatRole role = roles.get(i);
            int roleW = Math.min(cardW - 8, Math.max(24, Desk.fw(JurisdictionScreen.combatRoleLabel(role)) + 6));
            int roleX = cx + cardW - roleW - UiMetrics.GAP_TIGHT;
            int roleY = equipY + equipSz + 3;
            this.cards.add(new UnitCard(i, names.get(i), mobs.get(i), role, equips.get(i), canRemove,
                    cx, cy, cardW, cardH, portraitH, equipX, equipY, equipSz, roleX, roleY, roleW, roleH));
        }
    }

    private static CrowdData.Emitter.MobWeight findMobWeight(CrowdData.Emitter owner, ObjectKey key) {
        if (owner == null || owner.mobs == null || key == null) return null;
        for (CrowdData.Emitter.MobWeight w : owner.mobs) {
            if (w != null && key.equals(ObjectKey.of(w))) return w;
        }
        return null;
    }

    private static String friendlyMobName(CrowdData.Emitter.MobWeight w) {
        if (w == null) return "Steve";
        if (w.name != null && !w.name.isBlank()) return w.name;
        if (SkinPackFiles.isPackRow(w.id)) {
            ClientSkinPacks.Listing l = ClientSkinPacks.listing(w.id);
            if (l != null && l.name() != null && !l.name().isBlank()) return l.name();
        }
        if (YsmClientModels.isModelRow(w.id)) {
            for (YsmClientModels.Model m : YsmClientModels.models()) {
                if (m.listing() != null && w.id.equals(m.listing().rowId())) return m.listing().name();
            }
        }
        String id = w.id == null ? "Steve" : w.id;
        int colon = id.indexOf(':');
        return colon >= 0 ? id.substring(colon + 1) : id;
    }

    static int roleAccentColor(CombatRole role) {
        if (role == CombatRole.RANGED) return Desk.sea();
        if (role == CombatRole.FLEE) return Desk.error();
        return Desk.brass();
    }

    @Override public void tick() {
        super.tick();
        if (this.isPresetMode() && this.currentPreset() == null && this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
            return;
        }
        if (!this.isPresetMode() && this.liveTeam() == null && this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
            return;
        }
        if (this.nameDirty && this.nameSaveAtMs > 0L && System.currentTimeMillis() >= this.nameSaveAtMs) {
            this.flushNameEdit();
        }
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE && this.ctxMenu != null) {
            this.ctxMenu = null;
            return true;
        }
        if (this.nameBox != null && this.nameBox.isFocused()) {
            if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                this.flushNameEdit();
                this.nameBox.setFocused(false);
                this.setFocused(null);
                return true;
            }
            this.nameBox.keyPressed(key, scan, modifiers);
            return true;
        }
        boolean editingVal = this.getFocused() instanceof UiValue v && v.editing();
        if (key == GLFW.GLFW_KEY_DELETE && !editingVal) {
            UnitCard sel = this.selectedCard();
            if (sel != null) {
                this.ctxMenu = null;
                this.removeUnit(sel);
                return true;
            }
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public boolean mouseScrolled(double mx, double my, double dy) {
        if (this.ctxMenu != null) {
            this.ctxMenu = null;
            return true;
        }
        if (dy != 0 && Desk.hit(mx, my, this.gridX, this.gridY, this.gridW, this.gridH)) {
            int maxScroll = Math.max(0, this.contentHeight - this.gridH);
            if (maxScroll > 0) {
                this.scrollOffset = Compat1201.clamp(this.scrollOffset - (int) Math.round(dy * 24.0), 0, maxScroll);
                this.rebuildCards();
                return true;
            }
        }
        return super.mouseScrolled(mx, my, dy);
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (this.ctxMenu != null) {
            ContextMenu menu = this.ctxMenu;
            this.ctxMenu = null;
            if (button == 0 && Desk.hit(mx, my, menu.x(), menu.y(), menu.w(), menu.height())) {
                int idx = (int) Math.floor((my - menu.y() - 2) / menu.rowH());
                if (idx >= 0 && idx < menu.actions().size()) {
                    menu.actions().get(idx).run().run();
                }
                return true;
            }
            if (button == 0) return true;
        }

        if (button == 0 && this.nameBox != null
                && Desk.hit(mx, my, this.nameBox.getX() - 5, this.nameBox.getY() - 4, this.nameBox.getWidth() + 10, 17)) {
            return super.mouseClicked(Compat1201.clamp(mx, this.nameBox.getX(), this.nameBox.getX() + this.nameBox.getWidth() - 1),
                    this.nameBox.getY() + 4, button);
        }

        if (super.mouseClicked(mx, my, button)) return true;

        if (Desk.hit(mx, my, this.gridX, this.gridY, this.gridW, this.gridH)) {
            UnitCard hit = this.cardAt(mx, my);
            if (button == 1) {
                this.setFocused(null);
                if (hit != null) {
                    this.selectedUnit = hit.unitIndex();
                    this.openCardMenu(hit, (int) mx, (int) my);
                } else {
                    this.openEmptyGridMenu((int) mx, (int) my);
                }
                return true;
            }
            if (button == 0) {
                if (hit == null) {
                    this.selectedUnit = -1;
                    return true;
                }
                this.selectedUnit = hit.unitIndex();
                if (Desk.hit(mx, my, hit.equipX(), hit.equipY(), hit.equipSz(), hit.equipSz())) {
                    this.openUnitEquipment(hit);
                    return true;
                }
                if (Desk.hit(mx, my, hit.roleX(), hit.roleY(), hit.roleW(), hit.roleH())) {
                    this.cycleUnitRole(hit);
                    return true;
                }
                long now = System.currentTimeMillis();
                if (this.lastClickedUnit == hit.unitIndex() && now - this.lastClickMs <= DOUBLE_CLICK_MS) {
                    this.lastClickMs = 0L;
                    this.openUnitEquipment(hit);
                    return true;
                }
                this.lastClickedUnit = hit.unitIndex();
                this.lastClickMs = now;
                ToolSounds.step(true);
                return true;
            }
        }
        return false;
    }

    @Override protected void drawContent(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        // Left header config card
        int leftW = this.sideX - this.gridX - UiMetrics.GAP;
        Desk.card(gg, this.gridX, this.headerY, leftW, this.headerH);
        Desk.input(gg, this.nameBox, UiMetrics.ROW_H_COMPACT);
        int lblY = this.headerY + 5;
        PanelSkin.text(gg, Desk.tr("name"), this.nameBox.getX() - 4, lblY, Desk.soft());
        PanelSkin.textCenter(gg, Desk.tr("mode"), this.modeBtn.getX() + this.modeBtn.getWidth() / 2, lblY, Desk.soft());
        PanelSkin.textCenter(gg, Desk.tr("copies"), this.copiesVal.getX() + this.copiesVal.getWidth() / 2, lblY, Desk.soft());
        PanelSkin.textCenter(gg, Desk.tr("per"), this.sizeVal.getX() + this.sizeVal.getWidth() / 2, lblY, Desk.soft());
        PanelSkin.textCenter(gg, Desk.tr("spacing"), this.spacingVal.getX() + this.spacingVal.getWidth() / 2, lblY, Desk.soft());

        // Right formation diagram card
        Desk.card(gg, this.sideX, this.headerY, this.sideW, this.headerH);
        Desk.diagram(gg, this.sideX + 3, this.headerY + 3, this.sideW - 6, this.headerH - 6,
                this.currentMode(), (int) Math.round(this.currentSize()), this.currentSpacing(), true);

        // Main card grid container
        Desk.card(gg, this.gridX, this.gridY, this.gridW, this.gridH);
        if (this.cards.isEmpty()) {
            PanelSkin.textCenter(gg, Texts.tr("squad_card.empty"),
                    this.gridX + this.gridW / 2, this.gridY + this.gridH / 2 - 4, Desk.soft());
        } else {
            long now = System.currentTimeMillis();
            gg.flush();
            gg.enableScissor(this.gridX + 1, this.gridY + 1, this.gridX + this.gridW - 1, this.gridY + this.gridH - 1);
            try {
                for (UnitCard c : this.cards) {
                    if (c.y() + c.h() < this.gridY || c.y() > this.gridY + this.gridH) continue;
                    boolean selected = c.unitIndex() == this.selectedUnit;
                    boolean hovered = this.ctxMenu == null && Desk.hit(mouseX, mouseY, c.x(), c.y(), c.w(), c.h());
                    int roleCol = roleAccentColor(c.role());
                    boolean isFlee = c.role() == CombatRole.FLEE;

                    int cardFill = selected ? UiTheme.mix(Desk.bed(), roleCol, 0.22)
                            : (hovered ? UiTheme.mix(Desk.bed(), roleCol, 0.12) : Desk.well());
                    PanelSkin.fill(gg, c.x(), c.y(), c.w(), c.h(), cardFill);

                    // Top accent strip (FLEE always prominently red; selected extra crisp border)
                    int borderCol = selected ? (isFlee ? Desk.error() : Desk.brass())
                            : (isFlee ? UiTheme.mix(Desk.rim(), Desk.error(), hovered ? 0.95 : 0.72)
                            : (hovered ? roleCol : Desk.rim()));
                    PanelSkin.edge(gg, c.x(), c.y(), c.w(), c.h(), borderCol);
                    if (selected || isFlee) {
                        PanelSkin.fill(gg, c.x() + 1, c.y() + 1, c.w() - 2, selected ? 2 : 1, isFlee ? Desk.error() : Desk.brass());
                    }

                    // 3D portrait centered slightly left so top-right badges never obscure the face
                    int pW = Math.max(26, c.w() - 10);
                    int pH = Math.max(28, c.portraitH() - 4);
                    int pX = c.x() + 2;
                    int pY = c.y() + 3;
                    boolean allowRetry = this.previewRetryAt.getOrDefault(c.unitIndex(), 0L) <= now;
                    boolean shown = FieldPreview.show(gg, c.previewMob(),
                            (this.isPresetMode() ? "preset:" + this.presetId : this.owner.id) + ":" + c.unitIndex(),
                            "squad-card-ysm", c.unitIndex(), c.equipment(),
                            pX, pY, pW, pH, mouseX, mouseY, now, allowRetry, 0.92f);
                    if (!shown && allowRetry) {
                        this.previewRetryAt.put(c.unitIndex(), now + 1500L);
                    }

                    // Top-right Equipment button badge (14x14)
                    boolean eqHov = hovered && Desk.hit(mouseX, mouseY, c.equipX(), c.equipY(), c.equipSz(), c.equipSz());
                    ItemStack mainItem = bestPreviewEquip(c.equipment());
                    PanelSkin.fill(gg, c.equipX(), c.equipY(), c.equipSz(), c.equipSz(),
                            eqHov ? UiTheme.mix(Desk.bed(), Desk.brass(), 0.35) : Desk.bed());
                    PanelSkin.edge(gg, c.equipX(), c.equipY(), c.equipSz(), c.equipSz(),
                            eqHov ? Desk.brass() : (!mainItem.isEmpty() ? Desk.sea() : Desk.rim()));
                    if (!mainItem.isEmpty()) {
                        UnitEquipmentScreen.drawScaledItem(gg, mainItem, c.equipX() + 1, c.equipY() + 1, c.equipSz() - 2);
                    } else {
                        PanelSkin.glyph(gg, UiIcons.EQUIPMENT, c.equipX() + 2, c.equipY() + 2, 10, 0);
                    }

                    // Top-right Role pill directly below Equip icon (never overlaps face or feet)
                    boolean roleHov = hovered && Desk.hit(mouseX, mouseY, c.roleX(), c.roleY(), c.roleW(), c.roleH());
                    String roleTxt = JurisdictionScreen.combatRoleLabel(c.role());
                    int pillBg = roleHov ? UiTheme.mix(Desk.bed(), roleCol, 0.42) : UiTheme.mix(Desk.bed(), roleCol, 0.24);
                    PanelSkin.fill(gg, c.roleX(), c.roleY(), c.roleW(), c.roleH(), pillBg);
                    PanelSkin.edge(gg, c.roleX(), c.roleY(), c.roleW(), c.roleH(), roleCol);
                    PanelSkin.textCenter(gg, Desk.cut(roleTxt, c.roleW() - 2),
                            c.roleX() + c.roleW() / 2, c.roleY() + 2, roleHov ? 0xFFFFFF : roleCol);

                    // Bottom name strip
                    int nameY = c.y() + c.portraitH();
                    PanelSkin.fill(gg, c.x() + 1, nameY, c.w() - 2, LABEL_H - 1, Desk.bed());
                    PanelSkin.fill(gg, c.x() + 1, nameY, c.w() - 2, 1, Desk.rim());
                    PanelSkin.textCenter(gg, Desk.cut(c.name(), c.w() - 6),
                            c.x() + c.w() / 2, nameY + 4, selected ? Desk.ink() : UiTheme.text);
                }
            } finally {
                gg.disableScissor();
            }
            Desk.scroll(gg, this.gridX + this.gridW - 4, this.gridY + 4, this.gridH - 8, this.contentHeight, this.scrollOffset);
        }

        // Dedicated non-overlapping status strip between card grid and footer buttons
        int statusY = this.gridY + this.gridH + 3;
        boolean hasNotice = !this.notice.isBlank() && System.currentTimeMillis() < this.noticeUntilMs;
        String statusText = hasNotice ? this.notice : Texts.tr("squad_card.status_hint");
        int statusCol = hasNotice ? this.noticeColor : Desk.soft();
        PanelSkin.text(gg, Desk.cut(statusText, this.gridW - 60), this.gridX + 2, statusY, statusCol);
        String countTxt = this.cards.size() + " " + Desk.tr("roster_types");
        PanelSkin.textRight(gg, countTxt, this.gridX + this.gridW - 2, statusY, Desk.soft());
    }

    @Override protected void drawOverlay(GuiGraphics gg, int mouseX, int mouseY) {
        if (this.ctxMenu == null) return;
        ContextMenu m = this.ctxMenu;
        gg.flush();
        gg.pose().pushPose();
        try {
            gg.pose().translate(0.0f, 0.0f, 380.0f);
            PanelSkin.fill(gg, m.x() + 2, m.y() + 3, m.w(), m.height(), 0x101C25);
            Desk.card(gg, m.x(), m.y(), m.w(), m.height());
            for (int i = 0; i < m.actions().size(); i++) {
                ContextAction act = m.actions().get(i);
                int ry = m.y() + 2 + i * m.rowH();
                boolean hov = Desk.hit(mouseX, mouseY, m.x() + 2, ry, m.w() - 4, m.rowH());
                if (hov) {
                    PanelSkin.fill(gg, m.x() + 2, ry, m.w() - 4, m.rowH(),
                            UiTheme.mix(Desk.bed(), act.danger() ? Desk.error() : Desk.sea(), 0.24));
                }
                if (act.danger() && i > 0) {
                    PanelSkin.fill(gg, m.x() + 4, ry, m.w() - 8, 1, Desk.rim());
                }
                if (act.icon() >= 0) {
                    PanelSkin.glyph(gg, act.icon(), m.x() + 5, ry + 2, 12, 0);
                }
                PanelSkin.text(gg, Desk.cut(act.label(), m.w() - 24),
                        m.x() + 20, ry + 4, act.danger() ? Desk.error() : Desk.ink());
            }
        } finally {
            gg.pose().popPose();
        }
    }

    @Override protected void drawTooltips(GuiGraphics gg, int mouseX, int mouseY) {
        if (this.ctxMenu != null) return;
        UnitCard hit = this.cardAt(mouseX, mouseY);
        if (hit != null) {
            if (Desk.hit(mouseX, mouseY, hit.equipX(), hit.equipY(), hit.equipSz(), hit.equipSz())) {
                UiKit.tooltip(gg, Texts.tr("squad_card.tip_equip"), mouseX, mouseY);
                return;
            }
            if (Desk.hit(mouseX, mouseY, hit.roleX(), hit.roleY(), hit.roleW(), hit.roleH())) {
                UiKit.tooltip(gg, Texts.tr("squad_card.tip_role"), mouseX, mouseY);
                return;
            }
        }
        super.drawTooltips(gg, mouseX, mouseY);
    }

    private static ItemStack bestPreviewEquip(CrowdLoadouts.Profile profile) {
        if (profile == null) return ItemStack.EMPTY;
        for (CrowdLoadouts.Slot slot : new CrowdLoadouts.Slot[]{
                CrowdLoadouts.Slot.MAINHAND, CrowdLoadouts.Slot.OFFHAND,
                CrowdLoadouts.Slot.HEAD, CrowdLoadouts.Slot.CHEST}) {
            CrowdLoadouts.Choice ch = CrowdLoadouts.singleChoice(profile, slot);
            if (ch != null) {
                ItemStack stack = CrowdEquipmentRender.item(ch);
                if (stack != null && !stack.isEmpty()) return stack;
            }
        }
        return ItemStack.EMPTY;
    }
}
