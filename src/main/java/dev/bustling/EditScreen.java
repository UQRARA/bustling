package dev.bustling;

import static dev.bustling.Texts.tr;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 对象编辑器（实体列表 / 地表）。
 *
 * <p>版面单位：6px。外框内边距 6、分组间距 6、列表行距 15（14 内容 + 1 间隙）。
 * 面板 336×204（宽高比 1.647，与设置器一致）。</p>
 */
public final class EditScreen extends UiScreen {
    private static final int W = FRAME_W;
    private static final int H = FRAME_H;

    // —— 版面常量 ——
    private static final int BANNER_INSET = 3;
    private static final int PAD = 6;
    private static final int GAP = 6;
    private static final int TAB_Y = 27;
    private static final int TAB_H = 18;
    private static final int LIST_X = 6;
    private static final int LIST_ROW_H = 14;
    private static final int LIST_ROW_PITCH = 15;
    private static final int MENU_ROW_H = 14;
    private static final int GROUP_LIST_ACCENT = 0xe0bc69;
    private static final int GROUP_LIST_BACKGROUND = 0x5c4a28;
    private static final int GROUP_LIST_TEXT = 0xffdfa0;
    private static final UiValue.Colors GROUP_LIST_FIELD = new UiValue.Colors(
            0x4c391a, GROUP_LIST_TEXT, GROUP_LIST_ACCENT, 0xb69a60, GROUP_LIST_ACCENT);

    private static int page = 0;

    /** 仅调试：强制显示某行的悬浮预览（-Dbustling.uitest）。 */
    static boolean debugPreview;

    private final Set<CrowdTeams.ObjectKey> selectedMobs = new LinkedHashSet<>();
    private final Set<String> selectedGround = new LinkedHashSet<>();

    private UiButton pageObjectTab;
    private UiButton pageGroundTab;
    private UiButton whiteBtn;
    private UiButton skinBtn;
    private UiButton includeBtn;
    private UiButton excludeBtn;
    private UiButton plusBtn, removeBtn, resetBtn, packBtn, equipmentBtn;
    private UiButton saveGroupId, removeGroupMembers, dissolveGroup, mountBtn, savePresetBtn, loadPresetBtn;
    private EditBox groupIdField;
    private UiValue groupCopies, groupSize, groupSpacing;
    private final Set<UiValue> fixedWeights = new HashSet<>();
    private String knownGroupId;
    private final List<UiButton> rowModeFields = new ArrayList<>();
    private final List<UiButton> rowRoleFields = new ArrayList<>();
    private final List<UiValue> rowFields = new ArrayList<>();
    private int listWidth,listHeight,listTop,previewX,previewWidth,footerY,ruleY,buttonWidth,summaryY,optionY;
    private boolean previewVisible;
    private CrowdData.Emitter rowEmitter;
    private List<CrowdData.Emitter.MobWeight> boundRows = List.of();
    private List<CrowdTeams.ObjectKey> boundKeys = List.of();
    private final Map<CrowdTeams.ObjectKey, Integer> duplicateNumbers = new HashMap<>();
    private List<CrowdTeams.Team> boundGroups = List.of();
    private record ObjectRow(CrowdData.Emitter.MobWeight object, List<CrowdTeams.ObjectKey> keys, CrowdTeams.Team group) {}
    private final List<ObjectRow> displayRows = new ArrayList<>();
    private CrowdTeams.Team openTeam, lastClickedGroup;
    private long lastGroupClick;
    private Set<CrowdTeams.ObjectKey> dragBase = Set.of(), dragMoveKeys = Set.of(), dragClickedKeys = Set.of();
    private boolean selecting, dragging, dragOriginUngrouped, dragWasMultiSelected;
    private CrowdTeams.Team dropGroup;
    private double dragX, dragY, dragToX, dragToY;
    private record GroupAction(String label, boolean selected, Runnable action) {
        GroupAction(String label, Runnable action) { this(label, false, action); }
    }
    private List<GroupAction> groupMenu = List.of();
    private int menuX, menuY, menuWidth;
    private CrowdData.Emitter.MobWeight failedPreview;
    private static final String WHITE_LOCK = "edit.white_lock";
    private static final String DEFAULT_LOCK = "edit.default_lock";
    private int scroll;
    private int hoverRow = -1;

    private final Screen parent;
    public EditScreen() { this(null); }
    EditScreen(Screen parent) {
        super(tr("common.editor"));
        this.parent = parent;
    }

    @Override protected Screen parentScreen() { return parent; }

    // —— 基本信息 ——

    private static CrowdData.Emitter emitter() {
        return EditTool.selected();
    }

    private int visibleRows() {
        return Math.max(1, (listHeight - 3) / LIST_ROW_PITCH);
    }
    private static List<CrowdData.Emitter.MobWeight> entityRows(CrowdData.Emitter e) {
        return e == null ? List.of() : AppearanceModes.rows(e);
    }
    private boolean invertedLocked() { return NodeGeometry.inverted(emitter()); }
    private String editLockReason(){return tr(invertedLocked() ? "edit.inverted_locked" : WHITE_LOCK);}
    private boolean entityLocked() { return invertedLocked() || page == 0 && (emitter() == null || AppearanceModes.isWhite(emitter())); }
    private boolean defaultsOnly() {
        List<CrowdData.Emitter.MobWeight> rows = entityRows(emitter());
        return !rows.isEmpty() && rows.stream().allMatch(AppearanceModes::isDefault);
    }
    private boolean overList(double x,double y) {
        return x >= px(LIST_X) && x <= px(LIST_X+listWidth) && y >= py(listTop) && y <= py(listTop+listHeight);
    }

    private int rowCount() {
        CrowdData.Emitter emitter = emitter();
        if (emitter == null) {
            return 0;
        }
        if (page == 0) return displayRows.size();
        return groundRows(emitter).size();
    }

    private static List<String> groundRows(CrowdData.Emitter emitter) {
        List<String> rows = new ArrayList<>();
        if (emitter != null && emitter.groundBlocks != null) {
            rows.addAll(emitter.groundBlocks);
        }
        return rows;
    }

    private static String groundName(String id) {
        try {
            ResourceLocation rl = Compat1201.parseRl(id);
            Optional<Block> holder = BuiltInRegistries.BLOCK.getOptional(rl);
            if (holder.isPresent()) {
                Item item = holder.get().asItem();
                if (item != Items.AIR) {
                    return new ItemStack(item).getHoverName().getString();
                }
            }
        } catch (Throwable ignored) {
            // 返回原始 id
        }
        return id;
    }

    static String mobName(CrowdData.Emitter.MobWeight weight) {
        if (YsmClientModels.isModelRow(weight.id)) {
            var model = ClientSkinPacks.listing(weight.id);
            return model != null ? model.name() : tr("skin_pack.missing", weight.name);
        }
        if (SkinPackFiles.isPackRow(weight.id)) {
            var pack = ClientSkinPacks.listing(weight.id);
            if (pack != null) return pack.name();
            String name = weight.name == null || weight.name.isBlank() ? SkinPackFiles.packId(weight.id) : weight.name;
            return tr("skin_pack.missing", name);
        }
        return weight.name != null && !weight.name.isBlank()
                ? weight.name
                : MobLibrary.displayNameOf(weight.id);
    }

    // —— 布局 ——

    @Override
    protected int nominalWidth() {
        return W;
    }

    @Override
    protected int nominalHeight() {
        return H;
    }

    @Override
    protected int bannerInset() {
        return BANNER_INSET;
    }

    @Override
    protected int accentColor() {
        return UiTheme.walk;
    }

    @Override
    protected int titleIcon() {
        return page == 0 ? UiIcons.MODE_WALK : UiIcons.GROUND;
    }

    @Override
    protected String titleText() {
        CrowdData.Emitter emitter = emitter();
        return tr("edit.title", emitter == null ? tr("common.not_selected")
                : DiffuserData.isDiffuser(emitter) ? tr("common.device") : emitter.id);
    }

    @Override protected String backgroundMode(){return "edit";}
    @Override protected boolean showReset(){return openTeam == null;}
    @Override protected boolean canReset(){return emitter()!=null && !invertedLocked();}
    @Override protected String resetTip(){return tr("edit.reset");}
    @Override protected String resetLockReason(){return invertedLocked()?tr("edit.inverted_locked"):tr("common.select_group");}
    @Override protected void resetDefaults(){
        var current = emitter();
        if (current == null || NodeGeometry.inverted(current)) return;
        current.teams = null;
        current.equipment = null;
        AppearanceModes.reset(current);
        if (openTeam != null) {
            showGroup(null);
            return;
        }
        clearObjectSelection();
        selectedGround.clear();
        scroll = 0;
        rebuildRowFields();
        syncControls();
    }

    @Override
    protected void buildWidgets() {
        previewVisible = panelW >= 280 && panelH >= 190;
        previewWidth = previewVisible ? Math.min(84,panelW/4) : 0;
        listWidth = panelW - 2*PAD - (previewVisible ? previewWidth+GAP : 0);
        previewX = LIST_X + listWidth + GAP;
        boolean compact = panelH < 150;
        int tabY = compact ? 23 : TAB_Y;
        optionY = compact ? 42 : panelH >= 190 ? 58 : 51;
        summaryY = optionY + (compact ? 19 : 24);
        listTop = openTeam != null ? optionY + 2 * TAB_H + 9 : summaryY + (compact ? 11 : 14);
        footerY = panelH - 24; ruleY = footerY - 7;
        listHeight = Math.max(18, Math.min(openTeam == null ? 78 : 93, footerY - 13 - listTop));
        int buttonCount = page == 0 ? 5 : 3;
        buttonWidth = (panelW - 2 * PAD - (buttonCount - 1) * GAP) / buttonCount;
        int tabW = (panelW - 2 * PAD - GAP) / 2;
        groupIdField = null;
        equipmentBtn = null;
        mountBtn = null;
        savePresetBtn = null;
        loadPresetBtn = null;
        pageObjectTab = new UiButton(px(PAD), py(tabY), tabW, TAB_H, tr("edit.object_tab"),
                UiIcons.MODE_WALK, UiButton.Style.TAB, () -> switchPage(0));
        pageGroundTab = new UiButton(px(PAD + tabW + GAP), py(tabY), tabW, TAB_H, tr("edit.ground_tab"),
                UiIcons.GROUND, UiButton.Style.TAB, () -> switchPage(1));
        pageObjectTab.accent(this.accent).tip(tr("edit.object_tab_tip"));
        pageGroundTab.accent(this.accent).tip(tr("edit.ground_tab_tip"));
        this.addRenderableWidget(pageObjectTab);
        this.addRenderableWidget(pageGroundTab);

        if (page == 0 && openTeam != null) {
            buildGroupWidgets();
            rebuildRowFields();
            syncControls();
            return;
        }

        int optW = tabW;
        if (page == 0) {
            int opt3W = (panelW - 2 * PAD - 2 * GAP) / 3;
            int presetW = panelW - 2 * PAD - 2 * opt3W - 2 * GAP;
            whiteBtn = new UiButton(px(PAD), py(optionY), opt3W, TAB_H, tr("edit.white"),
                    UiIcons.APPEARANCE_WHITE, UiButton.Style.BUTTON, () -> setAppearance("white"));
            skinBtn = new UiButton(px(PAD + opt3W + GAP), py(optionY), opt3W, TAB_H, tr("edit.entities"),
                    UiIcons.APPEARANCE_SKIN, UiButton.Style.BUTTON, () -> setAppearance("entity"));
            loadPresetBtn = new UiButton(px(PAD + (opt3W + GAP) * 2), py(optionY), presetW, TAB_H,
                    tr("preset.open_btn"), UiIcons.EQUIPMENT, UiButton.Style.BUTTON, this::openLoadPresets);
            whiteBtn.accent(this.accent).tip(tr("edit.white_tip"));
            skinBtn.accent(this.accent).tip(tr("edit.entities_tip"));
            loadPresetBtn.accent(0xF59E0B).tip(tr("preset.open_layout_tip"));
            this.addRenderableWidget(whiteBtn);
            this.addRenderableWidget(skinBtn);
            this.addRenderableWidget(loadPresetBtn);
        } else {
            includeBtn = new UiButton(px(PAD), py(optionY), optW, TAB_H, tr("edit.include"),
                    UiIcons.GROUND_INCLUDE, UiButton.Style.BUTTON, () -> setGroundMode(0));
            excludeBtn = new UiButton(px(PAD + optW + GAP), py(optionY), optW, TAB_H, tr("edit.exclude"),
                    UiIcons.GROUND_EXCLUDE, UiButton.Style.BUTTON, () -> setGroundMode(1));
            includeBtn.accent(this.accent).tip(tr("edit.include_tip"));
            excludeBtn.accent(this.accent).tip(tr("edit.exclude_tip"));
            this.addRenderableWidget(includeBtn);
            this.addRenderableWidget(excludeBtn);
        }

        // 页脚动作
        plusBtn = new UiButton(px(PAD), py(footerY), buttonWidth, TAB_H, tr("edit.pick"),
                UiIcons.ACT_PICK, UiButton.Style.BUTTON, this::beginPick);
        plusBtn.accent(this.accent).tip(tr("edit.pick_tip"));
        this.addRenderableWidget(plusBtn);

        removeBtn = new UiButton(px(PAD + buttonWidth + GAP), py(footerY), buttonWidth, TAB_H,
                tr("common.delete"), UiIcons.MODE_DELETE, UiButton.Style.BUTTON, this::removeSelected);
        removeBtn.accent(this.accent).tip(tr("edit.remove_tip"));
        this.addRenderableWidget(removeBtn);

        resetBtn = new UiButton(px(PAD + (buttonWidth + GAP) * 2), py(footerY), buttonWidth, TAB_H,
                page == 0 ? tr("edit.balance") : tr("edit.clear"),
                page == 0 ? UiIcons.ACT_RESET : UiIcons.ACT_CLEAR,
                UiButton.Style.BUTTON, this::confirmListReset);
        resetBtn.accent(this.accent).tip(page == 0 ? tr("edit.balance_tip") : tr("edit.clear_ground"));
        this.addRenderableWidget(resetBtn);
        if (page == 0) {
            packBtn = new UiButton(px(PAD + (buttonWidth + GAP) * 3), py(footerY), buttonWidth, TAB_H,
                    tr("skin_pack.button"), UiIcons.APPEARANCE_SKIN, UiButton.Style.BUTTON, this::openPacks);
            packBtn.accent(accent).tip(tr("skin_pack.add_tip"));
            addRenderableWidget(packBtn);
            equipmentBtn = addRenderableWidget(new UiButton(px(PAD + (buttonWidth + GAP) * 4), py(footerY),
                    buttonWidth, TAB_H, tr("equipment.button"), UiIcons.EQUIPMENT, UiButton.Style.BUTTON, this::openEquipment));
        }

        rebuildRowFields();
        syncControls();
    }

    private void syncControls() {
        CrowdData.Emitter e=emitter(); boolean has=e!=null;
        boolean inverted = invertedLocked();
        boolean locked=entityLocked(), defaults=page==0 && defaultsOnly();
        String reason=!has?tr("common.select_group"):editLockReason();
        if (groupIdField != null) {
            var group = currentGroup();
            boolean ready = group != null && !locked && ClientCrowdStore.planningReady();
            groupIdField.setEditable(ready);
            groupCopies.lock(!ready, tr("planner.syncing"));
            groupSize.lock(!ready, tr("planner.syncing"));
            groupSpacing.lock(!ready, tr("planner.syncing"));
            if (group != null) {
                String currentId = groupId(CrowdTeams.of(e), group);
                if (!currentId.equals(knownGroupId) && groupIdField.getValue().equals(knownGroupId)) groupIdField.setValue(currentId);
                knownGroupId = currentId;
            }
            var renamed = ready ? renamedGroups(e, group) : null;
            saveGroupId.lock(!ready || renamed == null || renamed.equals(CrowdTeams.of(e)),
                    !ready ? tr("planner.syncing") : renamed == null ? tr("team.id_invalid") : tr("team.save_id"));
            removeGroupMembers.lock(!ready || selectedMobs.isEmpty(), tr("common.select_group"));
            dissolveGroup.lock(!ready, tr("planner.syncing"));
        } else {
            plusBtn.lock(!has || locked,reason);
            removeBtn.lock(!has || locked || defaults,defaults&&!locked?tr(DEFAULT_LOCK):reason);
            resetBtn.lock(!has || locked || defaults,defaults&&!locked?tr(DEFAULT_LOCK):reason);
            if (page == 0) {
                whiteBtn.lock(!has || inverted, reason);
                skinBtn.lock(!has || inverted, reason);
                packBtn.lock(locked, reason);
                if (loadPresetBtn != null) {
                    boolean canLoadPreset = has && !inverted && !DiffuserData.isDiffuser(e) && ClientCrowdStore.planningReady();
                    loadPresetBtn.lock(!canLoadPreset, has && !ClientCrowdStore.planningReady() ? tr("planner.syncing") : reason);
                }
            } else {
                includeBtn.lock(!has || inverted, reason);
                excludeBtn.lock(!has || inverted, reason);
            }
        }
        if (equipmentBtn != null) equipmentBtn.lock(!has || !ClientCrowdStore.planningReady(),
                has ? tr("planner.syncing") : reason);
        if (mountBtn != null) {
            var group = currentGroup();
            mountBtn.lock(!has || group == null || !ClientCrowdStore.planningReady(),
                    has ? tr("planner.syncing") : reason);
            mountBtn.setSelected(group != null && group.mount() != null);
        }
        if (savePresetBtn != null) {
            var group = currentGroup();
            savePresetBtn.lock(!has || group == null || !ClientCrowdStore.planningReady(),
                    has ? tr("planner.syncing") : reason);
        }
        for (UiValue field : rowFields) {
            field.lock(locked || fixedWeights.contains(field),
                    locked ? reason : openTeam == null && defaults ? tr(DEFAULT_LOCK) : tr("edit.single_weight"));
        }
        if (!rowModeFields.isEmpty() || !rowRoleFields.isEmpty()) {
            boolean ready = !locked && ClientCrowdStore.planningReady();
            String msg = locked ? reason : tr("planner.syncing");
            for (var mode : rowModeFields) mode.lock(!ready, msg);
            for (var role : rowRoleFields) role.lock(!ready, msg);
        }
    }

    private void buildGroupWidgets() {
        int backWidth = 19, nameX = PAD + backWidth + 8 + font.width(tr("team.id")) + 8;
        int saveWidth = 52, saveX = panelW - PAD - saveWidth;
        addRenderableWidget(new UiButton(px(PAD), py(optionY), backWidth, TAB_H, "", UiIcons.NAV_LEFT,
                UiButton.Style.BUTTON, () -> showGroup(null)).tip(tr("team.back")));
        groupIdField = addRenderableWidget(new EditBox(font, px(nameX + 4), py(optionY + 5),
                Math.max(12, saveX - nameX - 13), 12, Component.literal(tr("team.id"))));
        groupIdField.setBordered(false);
        groupIdField.setMaxLength(CrowdTeams.MAX_ID_LENGTH);
        knownGroupId = groupId(CrowdTeams.of(emitter()), openTeam);
        groupIdField.setValue(knownGroupId);
        saveGroupId = addRenderableWidget(new UiButton(px(saveX), py(optionY), saveWidth, TAB_H, tr("team.save_id"),
                -1, UiButton.Style.BUTTON, this::saveId));
        int third = (panelW - 2 * PAD - 2 * GAP) / 3, countY = optionY + TAB_H + UiMetrics.GAP_TIGHT;
        int fieldW = Math.min(48, Math.max(38, third / 2));
        groupCopies = addRenderableWidget(new UiValue(px(PAD + third - fieldW), py(countY), fieldW, UiMetrics.ROW_H_COMPACT, 1, CrowdTeams.MAX_COPIES, 1,
                () -> currentGroup() == null ? 1 : currentGroup().copiesCount(), value -> setPopulation((int)value, null), 0, true));
        groupSize = addRenderableWidget(new UiValue(px(PAD + 2 * third + GAP - fieldW), py(countY), fieldW, UiMetrics.ROW_H_COMPACT, 1, CrowdTeams.MAX_MEMBERS, 1,
                () -> currentGroup() == null ? 1 : currentGroup().sizePerCopy(), value -> setPopulation(null, (int)value), 0, true));
        groupSpacing = addRenderableWidget(new UiValue(px(panelW - PAD - fieldW), py(countY), fieldW, UiMetrics.ROW_H_COMPACT,
                CrowdTeams.MIN_SPACING, CrowdTeams.MAX_SPACING, 0.05, this::groupSpacingValue, this::setGroupSpacing, 2, true));
        groupSpacing.tip(tr("tool.spacing_tip"));
        int actionWidth = (panelW - 2 * PAD - 4 * GAP) / 5;
        int lastActionW = panelW - 2 * PAD - 4 * (actionWidth + GAP);
        removeGroupMembers = addRenderableWidget(new UiButton(px(PAD), py(footerY), actionWidth, TAB_H, tr("team.detach"),
                UiIcons.ACT_CLOSE, UiButton.Style.BUTTON, this::detachGroupMembers));
        dissolveGroup = addRenderableWidget(new UiButton(px(PAD + actionWidth + GAP), py(footerY), actionWidth, TAB_H,
                tr("team.dissolve"), UiIcons.MODE_DELETE, UiButton.Style.BUTTON, () -> detachGroupMembers(true)));
        mountBtn = addRenderableWidget(new UiButton(px(PAD + 2 * (actionWidth + GAP)), py(footerY), actionWidth,
                TAB_H, tr("mount.button"), UiIcons.APPEARANCE_SKIN, UiButton.Style.BUTTON, () -> openMount(currentGroup()))
                .accent(GROUP_LIST_ACCENT).tip(tr("mount.button_tip")));
        equipmentBtn = addRenderableWidget(new UiButton(px(PAD + 3 * (actionWidth + GAP)), py(footerY), actionWidth,
                TAB_H, tr("equipment.button"), UiIcons.EQUIPMENT, UiButton.Style.BUTTON, this::openEquipment).accent(GROUP_LIST_ACCENT));
        savePresetBtn = addRenderableWidget(new UiButton(px(PAD + 4 * (actionWidth + GAP)), py(footerY), lastActionW,
                TAB_H, tr("preset.save_short"), UiIcons.ACT_PLUS, UiButton.Style.BUTTON, () -> openSavePreset(currentGroup()))
                .accent(0x34D399).tip(tr("preset.save_group_tip")));
    }

    private void setPopulation(Integer copies, Integer size) {
        var group = currentGroup();
        if (group == null) return;
        updateTeam(group, group.withPopulation(copies == null ? group.copiesCount() : copies,
                size == null ? group.size() : size));
    }

    private double groupSpacingValue() {
        var group = currentGroup();
        var row = emitter();
        double fallback = row == null ? 0.9 : Compat1201.clamp(row.spacing, CrowdTeams.MIN_SPACING, CrowdTeams.MAX_SPACING);
        return group == null ? fallback : group.effectiveSpacing(fallback);
    }

    private void setGroupSpacing(double value) {
        var group = currentGroup();
        if (group == null) return;
        updateTeam(group, group.withSpacing(value));
    }

    private void updateTeam(CrowdTeams.Team current, CrowdTeams.Team replacement) {
        var row = emitter();
        if (row == null) return;
        var groups = CrowdTeams.of(row);
        int index = groups.indexOf(current);
        if (index < 0) return;
        var next = new ArrayList<>(groups);
        next.set(index, replacement);
        saveGroups(row, groups, List.copyOf(next));
    }

    private void rebuildObjectRows() {
        displayRows.clear();
        if (boundRows.isEmpty()) return;
        var active = currentGroup();
        if (active != null) {
            var members = new HashSet<>(active.objects());
            for (int i = 0; i < boundRows.size(); i++) if (members.contains(boundKeys.get(i))) {
                displayRows.add(new ObjectRow(boundRows.get(i), List.of(boundKeys.get(i)), null));
            }
            return;
        }
        var memberships = new HashMap<CrowdTeams.ObjectKey, CrowdTeams.Team>();
        for (var team : boundGroups) if (team.byObject()) {
            for (var key : team.objects()) memberships.put(key, team);
        }
        var displayedGroups = new HashSet<CrowdTeams.Team>();
        for (int i = 0; i < boundRows.size(); i++) {
            var key = boundKeys.get(i);
            var group = memberships.get(key);
            if (group == null) displayRows.add(new ObjectRow(boundRows.get(i), List.of(key), null));
            else if (displayedGroups.add(group)) displayRows.add(new ObjectRow(null, group.objects(), group));
        }
    }

    private static String groupId(List<CrowdTeams.Team> groups, CrowdTeams.Team team) {
        return team.id() == null ? tr("team.default_id", CrowdTeams.numberOf(groups, team)) : team.id();
    }

    static boolean sameGroup(CrowdTeams.Team a, CrowdTeams.Team b) {
        if (a == null || b == null || !a.byObject() || !b.byObject()) return false;
        return a.number() > 0 && b.number() > 0 ? a.number() == b.number() : a.objects().equals(b.objects());
    }

    private CrowdTeams.Team currentGroup() {
        if (openTeam == null || emitter() == null) return null;
        for (var group : CrowdTeams.of(emitter())) if (sameGroup(group, openTeam)) return group;
        return null;
    }

    private void showGroup(CrowdTeams.Team group) {
        if (group != null && emitter() != null && minecraft != null) {
            var row = emitter();
            var teams = CrowdTeams.of(row);
            int idx = teams.indexOf(group);
            if (idx >= 0) {
                setFocused(null);
                clearObjectSelection();
                lastClickedGroup = null;
                ToolSounds.gear();
                minecraft.setScreen(SquadCardScreen.forLiveSquad(this, row, idx, this::rebuildRowFields));
                return;
            }
        }
        setFocused(null);
        clearObjectSelection();
        lastClickedGroup = null;
        openTeam = group;
        scroll = 0;
        clearWidgets();
        init();
    }

    private List<CrowdTeams.Team> renamedGroups(CrowdData.Emitter row, CrowdTeams.Team group) {
        var groups = CrowdTeams.of(row);
        String name = groupIdField.getValue().strip();
        if (name.equals(groupId(groups, group))) return groups;
        if (name.isEmpty()) return null;
        var next = new ArrayList<>(groups);
        next.set(groups.indexOf(group), group.withId(name.equals(tr("team.default_id", CrowdTeams.numberOf(groups, group))) ? null : name));
        return CrowdTeams.valid(next) ? List.copyOf(next) : null;
    }

    private void saveId() {
        var row = emitter();
        var group = currentGroup();
        if (group == null) return;
        var renamed = renamedGroups(row, group);
        if (renamed != null && saveGroups(row, CrowdTeams.of(row), renamed)) {
            groupIdField.setValue(groupId(renamed, currentGroup()));
            setFocused(null);
        }
    }

    private void openModeMenu(CrowdTeams.Team target, int right, int y) {
        var row = emitter();
        if (row == null || entityLocked() || openTeam != null || !ClientCrowdStore.planningReady()) return;
        var groups = CrowdTeams.of(row);
        int index = groups.indexOf(target);
        if (index < 0) return;
        var actions = new ArrayList<GroupAction>();
        for (var mode : CrowdTeams.Mode.values()) {
            actions.add(new GroupAction(modeLabel(mode), target.mode() == mode, () -> {
                var next = new ArrayList<>(groups);
                next.set(index, target.withMode(mode));
                saveGroups(row, groups, List.copyOf(next));
            }));
        }
        showGroupMenu(actions, right - menuWidth(), y);
    }

    private void detachGroupMembers() { detachGroupMembers(false); }

    private void detachGroupMembers(boolean all) {
        var row = emitter();
        var group = currentGroup();
        if (group == null) return;
        var old = CrowdTeams.of(row);
        var removing = all ? Set.copyOf(group.objects()) : selectedMobs;
        var next = CrowdTeams.detach(old, removing);
        if (saveGroups(row, old, next)) {
            var remaining = group.objects().stream().filter(key -> !removing.contains(key)).toList();
            if (remaining.isEmpty()) showGroup(null);
            else {
                openTeam = group.withObjects(remaining);
                clearObjectSelection();
                rebuildRowFields();
            }
        }
    }

    /** Rebuild the visible rows' weight fields and group dropdowns after scrolling or changing view. */
    private void rebuildRowFields() {
        for(UiValue field:rowFields) removeWidget(field);
        rowFields.clear();
        fixedWeights.clear();
        for (var mode : rowModeFields) removeWidget(mode);
        rowModeFields.clear();
        for (var role : rowRoleFields) removeWidget(role);
        rowRoleFields.clear();
        rowEmitter = emitter();
        boundRows = page == 0 && !entityLocked() ? List.copyOf(entityRows(rowEmitter)) : List.of();
        boundKeys = boundRows.stream().map(CrowdTeams.ObjectKey::of).toList();
        numberDuplicates();
        boundGroups = page == 0 && rowEmitter != null ? List.copyOf(CrowdTeams.of(rowEmitter)) : List.of();
        rebuildObjectRows();
        var scope = displayRows.stream().filter(item -> item.object() != null).toList();
        int count = rowCount();
        scroll = Math.max(0, Math.min(scroll, count - visibleRows()));
        for (int i = 0; i < visibleRows() && i + scroll < count && page == 0; i++) {
            var entry = displayRows.get(i + scroll);
            int rowY = py(rowTop(i));
            if (entry.group() != null) {
                var team = entry.group();
                int x = modeFieldX(), w = modeFieldWidth();
                String label = UiKit.ellipsis(font, modeLabel(team.mode()), w - 21) + " ▾";
                var mode = new UiButton(x, rowY, w, 12, label, -1, UiButton.Style.BUTTON,
                        () -> openModeMenu(team, x + w, rowY + 12));
                rowModeFields.add(addRenderableWidget(mode.tip(tr("team.change_mode"))));
                continue;
            }
            CrowdData.Emitter group = rowEmitter;
            var row = entry.object();
            var team = currentGroup();
            UiValue field = new UiValue(px(LIST_X + listWidth - 46), rowY + 1, 40, 12,
                    0, 100, 1,
                    () -> relativeShare(scope, entry, currentGroup()) * 100,
                    value -> {
                        if (group == emitter() && !entityLocked()) applyShare(scope, entry, value / 100.0);
                    }, 0, true);
            if (scope.size() <= 1 || team == null && AppearanceModes.isDefault(row)) fixedWeights.add(field);
            field.tip(tr("edit.object_weight"));
            if (openTeam != null) field.colors(GROUP_LIST_FIELD);
            rowFields.add(field);
            addRenderableWidget(field);
            if (team != null && team.byObject() && !entry.keys().isEmpty()) {
                int unitIdx = team.objects().indexOf(Compat1201.first(entry.keys()));
                if (unitIdx >= 0) {
                    CrowdTeams.CombatRole eff = team.effectiveRole(unitIdx, CrowdLoadouts.hasRangedMainhand(team.effectiveUnitEquipment(unitIdx)));
                    int roleAccent = eff == CrowdTeams.CombatRole.RANGED ? 0x38BDF8
                            : eff == CrowdTeams.CombatRole.FLEE ? 0xE05252 : 0xF59E0B;
                    String roleTip = switch (eff) {
                        case RANGED -> tr("combat_role.ranged_tip");
                        case MELEE -> tr("combat_role.melee_tip");
                        case FLEE -> tr("combat_role.flee_tip");
                    };
                    UiButton roleBtn = new UiButton(px(LIST_X + listWidth - 78), rowY + 1, 29, 12,
                            JurisdictionScreen.combatRoleLabel(eff), -1, UiButton.Style.BUTTON,
                            () -> cycleUnitCombatRole(unitIdx, eff.next()))
                            .accent(roleAccent).tip(roleTip);
                    rowRoleFields.add(addRenderableWidget(roleBtn));
                }
            }
        }
    }

    private static boolean hasRangedEquip(CrowdLoadouts.Profile profile) {
        if (profile == null || profile.rows() == null || profile.rows().isEmpty()) return false;
        var mainHand = profile.rows().get(0);
        if (mainHand == null) return false;
        for (var choice : mainHand) {
            if (choice == null || choice.empty() || choice.percent() <= 0) continue;
            String id = choice.item();
            if (choice.gun() != null || id.startsWith("tacz:")
                    || "minecraft:bow".equals(id) || "minecraft:crossbow".equals(id) || "minecraft:trident".equals(id)) {
                return true;
            }
        }
        return false;
    }

    private void cycleUnitCombatRole(int unitIdx, CrowdTeams.CombatRole nextRole) {
        var row = emitter();
        var group = currentGroup();
        if (row == null || group == null || entityLocked() || !ClientCrowdStore.planningReady()) return;
        var old = CrowdTeams.of(row);
        int gIdx = old.indexOf(group);
        if (gIdx < 0) return;
        var updatedTeam = group.withRole(unitIdx, nextRole);
        var next = new ArrayList<>(old);
        next.set(gIdx, updatedTeam);
        if (saveGroups(row, old, List.copyOf(next))) {
            openTeam = updatedTeam;
            ToolSounds.step(true);
            rebuildRowFields();
        }
    }

    private void numberDuplicates() {
        duplicateNumbers.clear();
        var first = new HashMap<CrowdTeams.ObjectKey, CrowdTeams.ObjectKey>();
        var counts = new HashMap<CrowdTeams.ObjectKey, Integer>();
        for (var key : boundKeys) {
            var model = new CrowdTeams.ObjectKey(key.id(), key.variant());
            var initial = first.putIfAbsent(model, key);
            if (initial == null) continue;
            duplicateNumbers.putIfAbsent(initial, 1);
            duplicateNumbers.put(key, counts.merge(model, 2, (previous, ignored) -> previous + 1));
        }
    }

    private static double weight(ObjectRow row, CrowdTeams.Team team) {
        return Math.max(0, team == null ? row.object().weight : team.share(team.objects().indexOf(Compat1201.first(row.keys())), row.object().weight));
    }

    private static double relativeShare(List<ObjectRow> scope, ObjectRow target, CrowdTeams.Team team) {
        double total = scope.stream().mapToDouble(row -> weight(row, team)).sum();
        return total > 0 ? weight(target, team) / total : 1d / scope.size();
    }

    private void applyShare(List<ObjectRow> scope, ObjectRow target, double fraction) {
        if (scope.size() < 2 || !ClientCrowdStore.planningReady()) return;
        var team = currentGroup();
        double others = scope.stream().filter(row -> row != target).mapToDouble(row -> weight(row, team)).sum();
        var shares = team == null ? null : new ArrayList<Double>();
        if (team != null) for (int i = 0; i < team.objects().size(); i++) {
            int index = boundKeys.indexOf(team.objects().get(i));
            shares.add(Compat1201.clamp(team.share(i, index < 0 ? 0 : boundRows.get(index).weight), 0, 1));
        }
        for (var row : scope) {
            double ratio = row == target ? fraction : (1 - fraction) * (others > 0 ? weight(row, team) / others : 1d / (scope.size() - 1));
            if (shares == null) row.object().weight = ratio;
            else shares.set(team.objects().indexOf(Compat1201.first(row.keys())), Compat1201.clamp(ratio, 0, 1));
        }
        if (team == null) CrowdData.save();
        else updateTeam(team, team.withShares(shares));
    }

    private int modeFieldWidth() { return Compat1201.clamp(listWidth / 3, 42, 72); }

    private int modeFieldX() { return px(LIST_X + listWidth - 6 - modeFieldWidth()); }

    private int rowTop(int i) {
        return listTop + 2 + i * LIST_ROW_PITCH;
    }

    // —— 动作 ——

    private void switchPage(int target) {
        if (page == target) return;
        setFocused(null);
        page = target;
        clearObjectSelection();
        selectedGround.clear();
        scroll = 0;
        Minecraft.getInstance().setScreen(new EditScreen(parent));
    }

    private void openEquipment() {
        var row = emitter();
        var team = currentGroup();
        if (row == null || NodeGeometry.inverted(row) || !ClientCrowdStore.planningReady() || openTeam != null && team == null) return;
        String scope = team == null ? tr("equipment.layout") : groupId(CrowdTeams.of(row), team);
        minecraft.setScreen(new CrowdEquipmentScreen(this, row, team, scope));
    }

    private void openMount(CrowdTeams.Team team) {
        var row = emitter();
        if (row == null || team == null || !ClientCrowdStore.planningReady()) return;
        minecraft.setScreen(new CrowdMountScreen(this, row, team, groupId(CrowdTeams.of(row), team)));
    }

    private void openPacks() {
        CrowdData.Emitter group = emitter();
        if (group != null && !entityLocked()) {
            cancelFocusedValue();
            Minecraft.getInstance().setScreen(new SkinPackScreen(this, group.id));
        }
    }

    private void beginPick() {
        CrowdData.Emitter emitter = emitter();
        if (emitter == null || entityLocked()) return;
        EditTool.pickTargetId = emitter == null ? null : emitter.id;
        if (page == 0) {
            EditTool.groundMode = false;
            EditTool.selectMode = true;
        } else {
            EditTool.selectMode = false;
            EditTool.groundMode = true;
        }
        closePanels();
    }

    private void setAppearance(String appearance) {
        CrowdData.Emitter emitter = emitter();
        if (emitter != null && !NodeGeometry.inverted(emitter)) {
            AppearanceModes.set(emitter,appearance);
            clearObjectSelection(); scroll=0;
            rebuildRowFields(); syncControls();
        }
    }

    private void setGroundMode(int mode) {
        CrowdData.Emitter emitter = emitter();
        if (emitter != null && !NodeGeometry.inverted(emitter)) {
            emitter.groundMode = mode;
            CrowdData.save();
        }
    }

    private void confirmListReset() {
        if (page == 0) confirmAction(tr("edit.balance_confirm"), this::resetWeights);
        else confirmAction(tr("edit.clear_ground"), this::clearGround);
    }

    private void clearGround() {
        CrowdData.Emitter emitter = emitter();
        if (emitter != null) {
            emitter.groundBlocks = null;
            selectedGround.clear();
            CrowdData.save();
        }
    }

    private void resetWeights() {
        CrowdData.Emitter emitter = emitter();
        if (entityLocked() || defaultsOnly() || emitter == null || emitter.mobs == null || emitter.mobs.isEmpty()) {
            return;
        }
        var independent = displayRows.stream().map(ObjectRow::object).filter(java.util.Objects::nonNull).toList();
        for (var object : independent) object.weight = 1d / independent.size();
        CrowdData.save();
        rebuildRowFields();
    }

    private void removeSelected() {
        CrowdData.Emitter emitter = emitter();
        if (emitter == null || entityLocked()) {
            return;
        }
        if (page == 0) {
            if (defaultsOnly() || emitter.mobs == null || selectedMobs.isEmpty()) {
                return;
            }
            emitter.mobs.removeIf(weight -> selectedMobs.contains(CrowdTeams.ObjectKey.of(weight)));
            CrowdSizes.prune(emitter);
            setGroups(emitter, CrowdTeams.detach(CrowdTeams.of(emitter), selectedMobs));
            clearObjectSelection();
        } else {
            if (selectedGround.isEmpty()) {
                return;
            }
            if (emitter.groundBlocks != null) {
                emitter.groundBlocks.removeAll(selectedGround);
                if (emitter.groundBlocks.isEmpty()) {
                    emitter.groundBlocks = null;
                }
            }
            selectedGround.clear();
        }
        CrowdData.save();
        CrowdPresence.markInteractiveEdit();
        ToolSounds.remove();
        rebuildRowFields();
    }

    // —— 交互 ——

    private void clearObjectSelection() {
        selectedMobs.clear();
        selecting = dragging = dragOriginUngrouped = dragWasMultiSelected = false;
        dragBase = dragMoveKeys = dragClickedKeys = Set.of();
        dropGroup = null;
        groupMenu = List.of();
    }

    private boolean allUngrouped(Set<CrowdTeams.ObjectKey> keys) {
        if (keys.isEmpty()) return false;
        for (var group : boundGroups) {
            if (group.byObject() && group.objects().stream().anyMatch(keys::contains)) return false;
        }
        return true;
    }

    private boolean moveObjectsToGroup(CrowdTeams.Team group, Set<CrowdTeams.ObjectKey> keys) {
        var row = emitter();
        if (row == null || group == null || keys.isEmpty() || !ClientCrowdStore.planningReady()) return false;
        var groups = CrowdTeams.of(row);
        var next = CrowdTeams.addObjects(groups, group, keys);
        if (!saveGroups(row, groups, next)) return false;
        selectedMobs.clear();
        selectedMobs.addAll(keys);
        ToolSounds.commit();
        rebuildRowFields();
        return true;
    }

    private static void setGroups(CrowdData.Emitter row, List<CrowdTeams.Team> groups) {
        row.teams = groups.isEmpty() ? null : groups;
    }

    private boolean saveGroups(CrowdData.Emitter row, List<CrowdTeams.Team> expected, List<CrowdTeams.Team> groups) {
        var current = emitter();
        if (!sameLayout(row, current) || entityLocked() || !ClientCrowdStore.planningReady()
                || !expected.equals(CrowdTeams.of(current)) || groups.equals(expected) || !CrowdTeams.valid(groups)) return false;
        setGroups(current, groups);
        CrowdPresence.markInteractiveEdit();
        CrowdData.save();
        return true;
    }

    private static boolean sameLayout(CrowdData.Emitter a, CrowdData.Emitter b) {
        return a != null && b != null && CrowdEdits.key(a).equals(CrowdEdits.key(b));
    }

    private static String modeLabel(CrowdTeams.Mode mode) {
        return tr("team." + mode.name().toLowerCase(Locale.ROOT));
    }

    private void openLoadPresets() {
        var row = emitter();
        if (row == null || NodeGeometry.inverted(row) || DiffuserData.isDiffuser(row)
                || !ClientCrowdStore.planningReady() || minecraft == null) return;
        ToolSounds.gear();
        minecraft.setScreen(SquadPresetScreen.openLoad(this, row, () -> {
            clearObjectSelection();
            rebuildRowFields();
            syncControls();
        }));
    }

    private void openSavePreset(CrowdTeams.Team group) {
        var row = emitter();
        if (row == null || group == null || !ClientCrowdStore.planningReady() || minecraft == null) return;
        String label = groupId(CrowdTeams.of(row), group);
        ToolSounds.gear();
        minecraft.setScreen(SquadPresetScreen.openSave(this, row, group, label, null));
    }

    private void openGroupMenu(double x, double y) {
        var row = emitter();
        if (row == null || !ClientCrowdStore.planningReady()) return;
        var groups = CrowdTeams.of(row);
        var selected = new LinkedHashSet<CrowdTeams.ObjectKey>();
        for (var key : boundKeys) if (selectedMobs.contains(key)) selected.add(key);
        var actions = new ArrayList<GroupAction>();
        var group = selected.isEmpty() ? null
                : groups.stream().filter(team -> team.byObject() && team.objects().containsAll(selected)).findFirst().orElse(null);
        if (openTeam != null) {
            if (!selected.isEmpty()) actions.add(new GroupAction(tr("team.detach"), this::detachGroupMembers));
            var cur = currentGroup();
            if (cur != null) actions.add(new GroupAction(tr("preset.menu_save"), () -> openSavePreset(cur)));
        } else if (group != null) {
            actions.add(new GroupAction(tr("team.open"), () -> showGroup(group)));
            actions.add(new GroupAction(tr("mount.button"), () -> openMount(group)));
            actions.add(new GroupAction(tr("preset.menu_save"), () -> openSavePreset(group)));
            if (!NodeGeometry.inverted(row) && !DiffuserData.isDiffuser(row)) {
                actions.add(new GroupAction(tr("preset.menu_load"), this::openLoadPresets));
            }
            actions.add(new GroupAction(tr("team.dissolve"),
                    () -> saveGroups(row, groups, CrowdTeams.detach(groups, Set.copyOf(group.objects())))));
        } else if (!selected.isEmpty()) {
            var next = CrowdTeams.create(groups, selected);
            if (next.equals(groups)) {
                actions.add(new GroupAction(tr("team.full"), () -> saveGroups(row, groups, next)));
            } else {
                actions.add(new GroupAction(tr("team.create"), () -> saveGroups(row, groups, next)));
                actions.add(new GroupAction(tr("team.create_mount"), () -> {
                    var created = Compat1201.last(next);
                    if (saveGroups(row, groups, next)) {
                        clearObjectSelection();
                        openMount(created);
                    }
                }));
            }
        }
        if (openTeam == null && group == null) {
            if (selected.isEmpty() && !entityLocked()) {
                actions.add(new GroupAction(tr("squad_card.add_skin_ysm"), this::openPacks));
                actions.add(new GroupAction(tr("squad_card.pick_world"), this::beginPick));
            }
            if (!NodeGeometry.inverted(row) && !DiffuserData.isDiffuser(row)) {
                actions.add(new GroupAction(tr("preset.menu_load"), this::openLoadPresets));
            }
        }
        if (actions.isEmpty()) return;
        showGroupMenu(actions, (int)x, (int)y);
    }

    private void showGroupMenu(List<GroupAction> actions, int x, int y) {
        groupMenu = actions;
        menuWidth = menuWidth();
        UiRect safe = UiRect.fromBounds(UiMetrics.OVERLAY_MARGIN, UiMetrics.OVERLAY_MARGIN,
                Math.max(UiMetrics.OVERLAY_MARGIN, width - UiMetrics.OVERLAY_MARGIN),
                Math.max(UiMetrics.OVERLAY_MARGIN, Math.min(height - UiMetrics.OVERLAY_MARGIN, py(ruleY) - 3)));
        UiRect placed = UiRect.placeNearCursor(x, y, menuWidth, menuHeight(), 0, safe);
        menuX = placed.x();
        menuY = placed.y();
    }

    private int menuWidth() { return Math.min(120, width - 8); }

    private int menuHeight() { return groupMenu.size() * MENU_ROW_H + 4; }

    private int mobRowGrabRight(ObjectRow row) {
        if (row == null || row.object() == null) return px(LIST_X);
        int lx = px(LIST_X);
        Integer number = duplicateNumbers.get(Compat1201.first(row.keys()));
        String suffix = number == null ? "" : " #" + number;
        String label = UiKit.ellipsis(font, mobName(row.object()), listWidth - (openTeam != null ? 106 : 74) - font.width(suffix)) + suffix;
        int labelEnd = lx + 24 + font.width(label) + 14;
        return Math.min(modeFieldX() - 6, Math.max(lx + 72, labelEnd));
    }

    private int rowAt(double y) {
        double offset = y - py(listTop) - 2;
        int visible = (int)(offset / LIST_ROW_PITCH);
        int index = scroll + visible;
        return offset >= 0 && visible < visibleRows() && offset % LIST_ROW_PITCH < LIST_ROW_H && index < rowCount()
                ? index : -1;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
        if (!groupMenu.isEmpty() || dragging) return true;
        if (entityLocked() && overList(mouseX,mouseY)) return true;
        if (super.mouseScrolled(mouseX, mouseY, scrollY)) {
            return true;
        }
        int lx = px(LIST_X);
        int ly = py(listTop);
        if (mouseX >= lx && mouseX <= lx + listWidth && mouseY >= ly && mouseY <= ly + listHeight) {
            int max = Math.max(0, rowCount() - visibleRows());
            int before = scroll;
            scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(scrollY)));
            if (before != scroll) {
                rebuildRowFields();
            }
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!groupMenu.isEmpty()) {
            var actions = groupMenu;
            groupMenu = List.of();
            int local = (int)Math.floor(mouseY - menuY - 2);
            if (mouseX >= menuX && mouseX < menuX + menuWidth && mouseY >= menuY && mouseY < menuY + actions.size() * MENU_ROW_H + 4) {
                if (button == 0 && local >= 0 && local < actions.size() * MENU_ROW_H) actions.get(local / MENU_ROW_H).action().run();
                return true;
            }
        }
        if (entityLocked() && overList(mouseX,mouseY)) return true;
        if (page == 0 && overList(mouseX, mouseY) && button == 1) {
            int index = rowAt(mouseY);
            if (index >= 0 && index < displayRows.size()) {
                var clickedRow = displayRows.get(index);
                if (clickedRow.object() != null && !entityLocked()
                        && mouseX >= px(LIST_X) + 3 && mouseX < px(LIST_X) + 19 && ClientCrowdStore.planningReady()) {
                    var row = emitter();
                    var nextTier = CrowdSizes.get(row, clickedRow.object()).next();
                    CrowdSizes.set(row, clickedRow.object(), nextTier);
                    CrowdData.save();
                    ToolSounds.step(true);
                    return true;
                }
                var keys = clickedRow.keys();
                if (!selectedMobs.containsAll(keys)) {
                    selectedMobs.clear();
                    selectedMobs.addAll(keys);
                }
            } else {
                selectedMobs.clear();
            }
            setFocused(null);
            openGroupMenu(mouseX, mouseY);
            return true;
        }
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button != 0 || !overList(mouseX, mouseY) || emitter() == null) return false;
        int index = rowAt(mouseY);
        if (page == 0) {
            var clicked = index >= 0 && index < displayRows.size() ? displayRows.get(index) : null;
            var group = clicked == null ? null : clicked.group();
            long now = System.nanoTime();
            if (!Screen.hasControlDown() && !Screen.hasShiftDown() && group != null
                    && sameGroup(lastClickedGroup, group) && now - lastGroupClick <= 350_000_000L) {
                showGroup(group);
                return true;
            }
            lastClickedGroup = group;
            lastGroupClick = now;
            dragX = dragToX = mouseX;
            dragY = dragToY = mouseY;
            selecting = true;
            dragging = false;
            dropGroup = null;
            boolean hasGroups = !boundGroups.isEmpty() && ClientCrowdStore.planningReady();
            boolean clickedInMobBody = clicked != null && clicked.group() == null
                    && (selectedMobs.containsAll(clicked.keys()) || mouseX <= mobRowGrabRight(clicked));
            boolean canMoveDrag = openTeam == null && hasGroups && clickedInMobBody
                    && !Screen.hasControlDown() && !Screen.hasShiftDown() && !Screen.hasAltDown();
            dragOriginUngrouped = canMoveDrag;
            dragWasMultiSelected = canMoveDrag && selectedMobs.containsAll(clicked.keys()) && allUngrouped(selectedMobs);
            dragMoveKeys = dragWasMultiSelected ? Set.copyOf(selectedMobs)
                    : canMoveDrag ? Set.copyOf(clicked.keys()) : Set.of();
            dragClickedKeys = clicked == null ? Set.of() : Set.copyOf(clicked.keys());
            dragBase = Screen.hasControlDown() ? Set.copyOf(selectedMobs) : Set.of();
            if (clicked == null) {
                if (!Screen.hasControlDown()) selectedMobs.clear();
                return true;
            }
            if (Screen.hasShiftDown()) {
                selectedMobs.clear();
                for (var row : displayRows) selectedMobs.addAll(row.keys());
            } else if (Screen.hasControlDown()) {
                if (selectedMobs.containsAll(clicked.keys())) selectedMobs.removeAll(clicked.keys());
                else selectedMobs.addAll(clicked.keys());
            } else if (!dragWasMultiSelected) {
                selectedMobs.clear();
                selectedMobs.addAll(clicked.keys());
            }
        } else {
            if (index < 0) return false;
            List<String> rows = groundRows(emitter());
            String id = rows.get(index);
            if (Screen.hasShiftDown()) {
                selectedGround.clear();
                selectedGround.addAll(rows);
            } else if (Screen.hasControlDown()) {
                if (!selectedGround.remove(id)) {
                    selectedGround.add(id);
                }
            } else {
                selectedGround.clear();
                selectedGround.add(id);
            }
        }
        return true;
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (button != 0 || !selecting) return super.mouseDragged(x, y, button, dx, dy);
        if (!dragging && Math.hypot(x - dragX, y - dragY) < 3) return true;
        dragging = true;
        lastClickedGroup = null;
        dragToX = Compat1201.clamp(x, px(LIST_X) + 1, px(LIST_X + listWidth) - 1);
        dragToY = Compat1201.clamp(y, py(listTop) + 1, py(listTop + listHeight) - 1);
        if (dragOriginUngrouped) {
            dragToX = Compat1201.clamp(x, px(PAD), px(panelW - PAD));
            dragToY = Compat1201.clamp(y, py(listTop) - 10, py(listTop + listHeight) + 10);
            selectedMobs.clear();
            selectedMobs.addAll(dragMoveKeys);
            if (openTeam == null && overList(x, y)) {
                int targetIndex = rowAt(y);
                var targetRow = targetIndex >= 0 && targetIndex < displayRows.size() ? displayRows.get(targetIndex) : null;
                if (targetRow != null && targetRow.group() != null && ClientCrowdStore.planningReady()) {
                    dropGroup = targetRow.group();
                    return true;
                }
            }
            dropGroup = null;
            return true;
        }
        dropGroup = null;
        double top = Math.min(dragY, dragToY), bottom = Math.max(dragY, dragToY);
        selectedMobs.clear();
        selectedMobs.addAll(dragBase);
        for (int i = 0; i < visibleRows() && i + scroll < displayRows.size(); i++) {
            double rowY = py(rowTop(i));
            if (rowY <= bottom && rowY + LIST_ROW_H > top) selectedMobs.addAll(displayRows.get(i + scroll).keys());
        }
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (button != 0 || !selecting) return super.mouseReleased(x, y, button);
        if (dragging) {
            mouseDragged(x, y, button, 0, 0);
            if (dropGroup != null && !dragMoveKeys.isEmpty()) moveObjectsToGroup(dropGroup, dragMoveKeys);
        } else if (dragWasMultiSelected && !dragClickedKeys.isEmpty()) {
            selectedMobs.clear();
            selectedMobs.addAll(dragClickedKeys);
        }
        selecting = dragging = dragOriginUngrouped = dragWasMultiSelected = false;
        dropGroup = null;
        dragBase = dragMoveKeys = dragClickedKeys = Set.of();
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE && (!groupMenu.isEmpty() || selecting)) {
            if (selecting && dragging) {
                selectedMobs.clear();
                selectedMobs.addAll(dragBase);
            }
            groupMenu = List.of();
            selecting = dragging = false;
            dragBase = Set.of();
            return true;
        }
        if (groupIdField != null) {
            if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
                showGroup(null);
                return true;
            }
            if (groupIdField.isFocused() && (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || key == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER)) {
                saveId();
                return true;
            }
        }
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_DELETE
                && !(groupIdField != null && groupIdField.isFocused())
                && !(getFocused() instanceof UiValue v && v.editing())) {
            boolean hasSel = page == 0 ? !selectedMobs.isEmpty() : !selectedGround.isEmpty();
            if (hasSel && !entityLocked()) {
                removeSelected();
                return true;
            }
        }
        return super.keyPressed(key, scan, modifiers);
    }

    // —— 绘制 ——

    @Override
    protected void drawContent(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        CrowdData.Emitter emitter = emitter();
        boolean has = emitter != null;
        if (openTeam != null && (!sameLayout(emitter, rowEmitter) || entityLocked() || currentGroup() == null)) showGroup(null);
        if (emitter != rowEmitter) {
            if (!sameLayout(emitter, rowEmitter)) {
                clearObjectSelection();
                selectedGround.clear();
                scroll = 0;
            }
            failedPreview = null;
            rebuildRowFields();
            if (selectedMobs.retainAll(boundKeys)) groupMenu = List.of();
        } else if (page == 0) {
            List<CrowdData.Emitter.MobWeight> current = entityLocked() ? List.of() : entityRows(emitter);
            if (!boundRows.equals(current) || emitter != null && !boundGroups.equals(CrowdTeams.of(emitter))) {
                failedPreview = null;
                rebuildRowFields();
                if (selectedMobs.retainAll(boundKeys)) groupMenu = List.of();
            }
        }
        syncControls();

        pageObjectTab.setSelected(page == 0);
        pageGroundTab.setSelected(page == 1);
        if (openTeam == null) {
            plusBtn.setSelected(page == 0 ? EditTool.selectMode : EditTool.groundMode);
            if (page == 0) {
                whiteBtn.setSelected(has && AppearanceModes.isWhite(emitter));
                skinBtn.setSelected(has && !AppearanceModes.isWhite(emitter));
            } else {
                includeBtn.setSelected(has && emitter.groundMode == 0);
                excludeBtn.setSelected(has && emitter.groundMode == 1);
            }
        }

        // 摘要行（文字底边与列表之间留 6px，且不再与铜线重叠）
        int summaryY = py(this.summaryY);
        int colRight = px(LIST_X + listWidth - GAP);
        if (openTeam != null) {
            int third = (panelW - 2 * PAD - 2 * GAP) / 3;
            UiKit.text(gg, tr("team.id"), px(PAD + 27), py(optionY + 5), UiTheme.muted);
            UiKit.listBox(gg, groupIdField.getX() - 4, py(optionY), groupIdField.getWidth() + 8, TAB_H);
            UiKit.text(gg, tr("team.copies"), px(PAD), groupCopies.getY() + 5, UiTheme.muted);
            UiKit.text(gg, tr("team.size"), px(PAD + third + GAP), groupSize.getY() + 5, UiTheme.muted);
            UiKit.text(gg, tr("tool.spacing"), px(panelW - PAD - third), groupSpacing.getY() + 5, UiTheme.muted);
        } else if (page == 0) {
            int total = has && WorldSystem.enabled && !NodeGeometry.inverted(emitter) ? WorldSystem.count(emitter) : 0;
            String header = !has ? tr("common.no_group")
                    : WorldSystem.ragdollCombat && total > 0
                    ? tr("common.population_alive", CrowdRagdolls.aliveCount(emitter, total), total)
                    : tr("common.population", CrowdRoster.regularCount(emitter));
            UiKit.text(gg, header, px(PAD), summaryY, UiTheme.muted);
            UiKit.textRight(gg, "%", colRight, summaryY, UiTheme.dim);
            if (!entityLocked() && !boundRows.isEmpty()) {
                int hintX = px(PAD) + font.width(header) + 12;
                int hintW = colRight - hintX - 14;
                String hint = tr("team.hint");
                if (hintW >= font.width(hint)) UiKit.textCenter(gg, hint, hintX + hintW / 2, summaryY, UiTheme.dim);
            }
        } else {
            int count = has && emitter.groundBlocks != null ? emitter.groundBlocks.size() : 0;
            UiKit.text(gg, has ? tr("edit.ground_count", count) : tr("common.no_group"), px(PAD), summaryY, UiTheme.muted);
        }

        // 列表 + 预览
        int listX = px(LIST_X), listY = py(listTop);
        if (openTeam != null) {
            UiKit.field(gg, listX, listY, listWidth, listHeight, GROUP_LIST_BACKGROUND);
            UiKit.fillA(gg, listX + 1, listY + 1, listWidth - 2, listHeight - 2, GROUP_LIST_ACCENT, 28);
            gg.renderOutline(listX, listY, listWidth, listHeight, UiTheme.alpha(GROUP_LIST_ACCENT, 195));
        } else {
            UiKit.listBox(gg, listX, listY, listWidth, listHeight);
            UiKit.fillA(gg, listX + 1, listY + 1, listWidth - 2, 1, UiTheme.shade, 130);
        }

        hoverRow = -1;
        try (var clip = UiScissor.push(gg, listX + 1, listY + 1, Math.max(0, listWidth - 2), Math.max(0, listHeight - 2))) {
            if (page == 0) {
                drawMobRows(gg, emitter, mouseX, mouseY);
            } else {
                drawGroundRows(gg, emitter, mouseX, mouseY);
            }
        }
        drawScrollbar(gg);
        drawPreviewPane(gg, emitter);
        if(entityLocked()&&has){
            UiKit.fillA(gg,px(LIST_X)+1,py(listTop)+1,listWidth-2,listHeight-2,UiTheme.shade,205);
            UiKit.icon(gg,UiIcons.LOCK,px(LIST_X+listWidth/2-6),py(listTop+Math.max(1,listHeight/2-15)),UiTheme.dim);
            if(listHeight>=34)UiKit.textCenter(gg,(page==0?tr("edit.objects_locked"):tr("edit.ground_locked")),px(LIST_X+listWidth/2),py(listTop+listHeight/2+1),UiTheme.dim);
        }

        // 页脚
        UiKit.rule(gg, px(PAD), py(ruleY), panelW - 2 * PAD);
    }

    private void drawMobRows(GuiGraphics gg, CrowdData.Emitter emitter, int mouseX, int mouseY) {
        int lx = px(LIST_X);
        if (emitter == null) {
            drawEmptyHint(gg, tr("edit.no_entities"));
            return;
        }
        var rows = displayRows;
        int total = rows.size();
        int maxScroll = Math.max(0, total - visibleRows());
        scroll = Math.max(0, Math.min(scroll, maxScroll));
        for (int i = 0; i < visibleRows(); i++) {
            int index = i + scroll;
            if (index >= total) {
                break;
            }
            var item = rows.get(index);
            int rowY = py(rowTop(i));
            boolean selected = selectedMobs.containsAll(item.keys());
            boolean hover = mouseX >= lx && mouseX <= lx + listWidth && mouseY >= rowY - 1
                    && mouseY <= rowY + LIST_ROW_H - 1;
            if (hover) {
                hoverRow = index;
            }
            boolean dropTarget = dragging && item.group() != null && sameGroup(item.group(), dropGroup);
            drawRowBackground(gg, lx, rowY, listWidth, selected, hover || dropTarget);
            if (dropTarget) {
                UiKit.fillA(gg, lx + 1, rowY - 1, listWidth - 2, LIST_ROW_H, GROUP_LIST_ACCENT, 70);
                gg.renderOutline(lx + 1, rowY - 1, listWidth - 2, LIST_ROW_H, UiTheme.alpha(GROUP_LIST_ACCENT, 230));
            }
            if (item.group() == null) {
                var tier = CrowdSizes.get(emitter, item.object());
                boolean overBadge = hover && mouseX >= lx + 3 && mouseX < lx + 19;
                if (overBadge) UiKit.fillA(gg, lx + 4, rowY, 14, 14, tier.tint, 55);
                UiKit.icon(gg, tier.icon, lx + 5, rowY + 1, tier.tint);
                Integer number = duplicateNumbers.get(Compat1201.first(item.keys()));
                String suffix = number == null ? "" : " #" + number;
                String label = UiKit.ellipsis(font, mobName(item.object()), listWidth - (openTeam != null ? 106 : 74) - font.width(suffix)) + suffix;
                UiKit.text(gg, label, lx + 20, rowY + 3, openTeam == null ? UiTheme.text : GROUP_LIST_TEXT);
                continue;
            }
            var group = item.group();
            String details = tr("team.population", group.copiesCount(), group.sizePerCopy());
            if (group.mount() != null) details = CrowdMounts.displayName(group.mount()) + " · " + details;
            int right = modeFieldX() - 7;
            int detailsWidth = Math.min(font.width(details), Math.max(0, (right - lx - 20) / 2));
            UiKit.icon(gg, UiIcons.STAT_PEOPLE, lx + 5, rowY + 1, accent);
            UiKit.text(gg, UiKit.ellipsis(font, groupId(boundGroups, group), right - lx - detailsWidth - 29), lx + 20, rowY + 3, UiTheme.text);
            if (detailsWidth > 12) UiKit.textRight(gg, UiKit.ellipsis(font, details, detailsWidth), right, rowY + 3, UiTheme.muted);
        }
        if (total == 0) {
            drawEmptyHint(gg, tr("edit.no_entities"));
        }
        if (debugPreview && hoverRow < 0 && total > 0) {
            hoverRow = Math.min(2, total - 1);
        }
    }

    private void drawGroundRows(GuiGraphics gg, CrowdData.Emitter emitter, int mouseX, int mouseY) {
        int lx = px(LIST_X);
        int ly = py(listTop);
        List<String> rows = groundRows(emitter);
        if (rows.isEmpty()) {
            drawEmptyHint(gg, tr("edit.no_ground"));
            return;
        }
        int maxScroll = Math.max(0, rows.size() - visibleRows());
        scroll = Math.max(0, Math.min(scroll, maxScroll));
        for (int i = 0; i < visibleRows(); i++) {
            int index = i + scroll;
            if (index >= rows.size()) {
                break;
            }
            String id = rows.get(index);
            int rowY = py(rowTop(i));
            boolean selected = selectedGround.contains(id);
            boolean hover = mouseX >= lx && mouseX <= lx + listWidth && mouseY >= rowY - 1
                    && mouseY <= rowY + LIST_ROW_H - 1;
            if (hover) {
                hoverRow = index;
            }
            drawRowBackground(gg, lx, rowY, listWidth, selected, hover);
            String name = UiKit.ellipsis(Minecraft.getInstance().font, groundName(id), listWidth - 16);
            UiKit.text(gg, name, lx + 8, rowY + 3, UiTheme.text);
        }
    }

    @Override protected void drawOverlay(GuiGraphics gg, int mouseX, int mouseY) {
        if (dragging) {
            if (dragOriginUngrouped) {
                boolean hasTarget = dropGroup != null;
                String badge = hasTarget ? "+ " + groupId(boundGroups, dropGroup)
                        : tr("edit.drag_move", dragMoveKeys.size());
                int bw = Math.min(136, font.width(badge) + 12);
                int bx = Compat1201.clamp((int)dragToX + 8, 4, width - bw - 4);
                int by = Compat1201.clamp((int)dragToY - 7, 4, height - 18);
                int borderColor = hasTarget ? GROUP_LIST_ACCENT : listAccent();
                gg.flush();
                gg.pose().pushPose();
                try {
                    gg.pose().translate(0, 0, 400);
                    gg.fill(bx, by, bx + bw, by + 14, UiStyle.orbit() ? 0xff000000 | UiTheme.card : 0xec222730);
                    gg.renderOutline(bx, by, bw, 14, UiTheme.alpha(borderColor, hasTarget ? 235 : 185));
                    UiKit.text(gg, UiKit.ellipsis(font, badge, bw - 8), bx + 4, by + 3,
                            hasTarget ? (UiStyle.orbit() ? 0x775013 : GROUP_LIST_ACCENT) : UiTheme.text);
                    gg.flush();
                } finally {
                    gg.pose().popPose();
                }
            } else {
                int x = (int)Math.min(dragX, dragToX), y = (int)Math.min(dragY, dragToY);
                int w = Math.max(1, (int)Math.abs(dragX - dragToX)), h = Math.max(1, (int)Math.abs(dragY - dragToY));
                UiKit.fillA(gg, x, y, w, h, listAccent(), 35);
                gg.renderOutline(x, y, w, h, UiTheme.alpha(listAccent(), 205));
            }
        }
        if (groupMenu.isEmpty()) return;
        gg.flush();
        gg.pose().pushPose();
        try {
            gg.pose().translate(0, 0, 400);
            gg.fill(menuX, menuY, menuX + menuWidth, menuY + menuHeight(), UiStyle.orbit() ? 0xff000000 | UiTheme.card : 0xff202630);
            int highlight = listAccent();
            gg.renderOutline(menuX, menuY, menuWidth, menuHeight(), UiTheme.alpha(highlight, 185));
            for (int i = 0; i < groupMenu.size(); i++) {
                var item = groupMenu.get(i);
                int y = menuY + 2 + i * MENU_ROW_H;
                boolean hovered = mouseX >= menuX && mouseX < menuX + menuWidth && mouseY >= y && mouseY < y + MENU_ROW_H;
                if (hovered || item.selected()) UiKit.fillA(gg, menuX + 2, y, menuWidth - 4, MENU_ROW_H, highlight, hovered ? 65 : 40);
                if (item.selected()) UiKit.fillA(gg, menuX + 5, y + 5, 3, 3, highlight, 230);
                UiKit.text(gg, UiKit.ellipsis(font, item.label(), menuWidth - 18), menuX + 12, y + 3,
                        openTeam == null || UiStyle.orbit() ? UiTheme.text : GROUP_LIST_TEXT);
            }
            gg.flush();
        } finally {
            gg.pose().popPose();
        }
    }

    @Override protected void drawTooltips(GuiGraphics gg,int mouseX,int mouseY){
        if (dragging || !groupMenu.isEmpty()) return;
        if(entityLocked()&&emitter()!=null&&overList(mouseX,mouseY)){
            gg.flush();UiKit.tooltip(gg,editLockReason(),mouseX,mouseY);return;
        }
        if (page == 0 && overList(mouseX, mouseY) && hoverRow >= 0 && hoverRow < displayRows.size()) {
            var item = displayRows.get(hoverRow);
            if (item.object() != null && mouseX >= px(LIST_X) + 3 && mouseX < px(LIST_X) + 19) {
                gg.flush();
                UiKit.tooltip(gg, tr(CrowdSizes.get(emitter(), item.object()).key + "_tip"), mouseX, mouseY);
                return;
            }
            if (mouseX < modeFieldX() && item.group() != null) {
                gg.flush();
                UiKit.tooltip(gg, tr("team.open_tip"), mouseX, mouseY);
                return;
            }
        }
        super.drawTooltips(gg,mouseX,mouseY);
    }

    private void drawRowBackground(GuiGraphics gg, int lx, int rowY, int w, boolean selected, boolean hover) {
        if (selected) {
            UiKit.fillA(gg, lx + 1, rowY - 1, w - 2, LIST_ROW_H, listAccent(), 34);
            UiKit.fillA(gg, lx + 1, rowY - 1, 2, LIST_ROW_H, listAccent(), 220);
        } else if (hover) {
            UiKit.fillA(gg, lx + 1, rowY - 1, w - 2, LIST_ROW_H, openTeam == null ? UiTheme.hover : GROUP_LIST_ACCENT, 70);
        }
    }

    private int listAccent() { return openTeam != null ? GROUP_LIST_ACCENT : accent; }

    private void drawEmptyHint(GuiGraphics gg, String text) {
        UiKit.text(gg, UiKit.ellipsis(font, text, listWidth - 16), px(LIST_X) + 8, py(listTop) + 6,
                openTeam == null ? UiTheme.dim : GROUP_LIST_ACCENT);
    }

    private void drawScrollbar(GuiGraphics gg) {
        int total = rowCount();
        int visible = visibleRows();
        if (total <= visible) {
            return;
        }
        int lx = px(LIST_X + listWidth) - 5;
        int ly = py(listTop) + 2;
        int trackH = listHeight - 4;
        UiKit.fill(gg, lx, ly, 3, trackH, UiTheme.alpha(openTeam == null ? UiTheme.field : GROUP_LIST_ACCENT, openTeam == null ? 200 : 60));
        int thumbH = Math.max(10, trackH * visible / total);
        int maxScroll = total - visible;
        int thumbY = ly + (trackH - thumbH) * scroll / Math.max(1, maxScroll);
        int u = UiAtlas.THUMB_U;
        int v = UiAtlas.THUMB_V;
        UiKit.blit(gg, UiKit.TEX_PANEL, lx, thumbY, u, v, 3, Math.min(thumbH, UiAtlas.THUMB_H), listAccent());
        if (thumbH > UiAtlas.THUMB_H) {
            UiKit.fill(gg, lx, thumbY + UiAtlas.THUMB_H, 3, thumbH - UiAtlas.THUMB_H,
                    UiTheme.alpha(listAccent(), 150));
        }
    }

    /** 右侧常驻预览窗格：悬浮行时显示 3D 模型。 */
    private void drawPreviewPane(GuiGraphics gg, CrowdData.Emitter emitter) {
        if(!previewVisible)return;
        int x = px(previewX);
        int y = py(listTop);
        UiKit.listBox(gg, x, y, previewWidth, listHeight);
        UiKit.fillA(gg, x + 1, y + 1, previewWidth - 2, 1, UiTheme.shade, 130);

        if (page != 0) {
            int count = emitter != null && emitter.groundBlocks != null ? emitter.groundBlocks.size() : 0;
            UiKit.icon(gg, UiIcons.GROUND, x + previewWidth / 2 - 6, y + 22, UiTheme.dim);
            UiKit.textCenter(gg, tr("edit.ground_list"), x + previewWidth / 2, y + 42, UiTheme.dim);
            UiKit.textCenter(gg, tr("common.count_items", count), x + previewWidth / 2, y + 54, UiTheme.muted);
            return;
        }

        if(entityLocked()){
            UiKit.icon(gg,UiIcons.LOCK,x+previewWidth/2-6,y+Math.max(2,listHeight/2-6),UiTheme.dim);
            return;
        }
        var hovered = hoverRow >= 0 && hoverRow < displayRows.size() ? displayRows.get(hoverRow) : null;
        if (hovered != null && hovered.group() != null) {
            var g = hovered.group();
            UiKit.icon(gg, UiIcons.STAT_PEOPLE, x + previewWidth / 2 - 6, y + 10, accent);
            UiKit.textCenter(gg, UiKit.ellipsis(font, groupId(boundGroups, g), previewWidth - 8),
                    x + previewWidth / 2, y + 26, UiTheme.text);
            UiKit.textCenter(gg, modeLabel(g.mode()), x + previewWidth / 2, y + 38, UiTheme.muted);
            if (g.mount() != null) {
                UiKit.textCenter(gg, UiKit.ellipsis(font, tr("mount.badge", CrowdMounts.displayName(g.mount())),
                        previewWidth - 8), x + previewWidth / 2, y + 51, UiStyle.orbit() ? 0x775013 : GROUP_LIST_ACCENT);
            }
            return;
        }
        var weight = FieldPreview.idle(hovered == null ? null : hovered.object(), emitter, openTeam);
        if (weight == null) {
            UiKit.icon(gg, UiIcons.STAT_PEOPLE, x + previewWidth / 2 - 6, y + 20, openTeam == null ? UiTheme.dim : listAccent());
            UiKit.textCenter(gg, openTeam == null ? tr("edit.model_preview") : tr("team.open"), x + previewWidth / 2, y + 40, UiTheme.dim);
            return;
        }

        UiKit.fillA(gg, x + 2, y + 2, previewWidth - 4, 12, accent, 55);
        String name = UiKit.ellipsis(Minecraft.getInstance().font, mobName(weight), previewWidth - 6);
        UiKit.textCenter(gg, name, x + previewWidth / 2, y + 4, UiTheme.text);
        var sizeTier = CrowdSizes.get(emitter, weight);

        if (AppearanceModes.isDefault(weight)) {
            FieldPreview.editor(gg, weight, sizeTier, x, y, previewWidth, listHeight);
            return;
        }
        if (SkinPackFiles.isPackRow(weight.id)) {
            SkinLibrary.Skin skin = ClientSkinPacks.pickSkin(weight, emitter.id, 0);
            if (skin != null) {
                renderPackPreview(gg, skin, x, y, sizeTier);
                if (sizeTier != CrowdSizes.Tier.MEDIUM && listHeight >= 64) {
                    UiKit.textCenter(gg, tr(sizeTier.key), x + previewWidth / 2, y + listHeight - 13, sizeTier.tint);
                }
            } else {
                UiKit.textCenter(gg, tr("skin_pack.unavailable"), x + previewWidth / 2,
                        y + listHeight / 2, UiTheme.dim);
            }
            return;
        }
        if ((weight != failedPreview || YsmClientModels.isModelRow(weight.id))
                && renderPreview(gg, weight, x, y, sizeTier)) {
            if (sizeTier != CrowdSizes.Tier.MEDIUM && listHeight >= 64) {
                UiKit.textCenter(gg, tr(sizeTier.key), x + previewWidth / 2, y + listHeight - 13, sizeTier.tint);
            }
            return;
        }
        failedPreview = weight;
        UiKit.textCenter(gg, tr("edit.no_preview"), x + previewWidth / 2, y + listHeight / 2, UiTheme.dim);
    }

    private void renderPackPreview(GuiGraphics gg, SkinLibrary.Skin skin, int x, int y, CrowdSizes.Tier sizeTier) {
        gg.enableScissor(x + 2, y + 15, x + previewWidth - 2, y + listHeight - 2);
        try {
            float scale = Math.min(22, (listHeight - 24) * .5f) * Math.min(1.18f, sizeTier.scaleFactor());
            float spin = (System.currentTimeMillis() % 5000) * (360.0f / 5000.0f);
            ModelPreview.skin(gg, skin, x + previewWidth / 2.0, y + listHeight - 7.0, scale, spin);
        } finally {
            gg.disableScissor();
        }
    }

    private boolean renderPreview(GuiGraphics gg, CrowdData.Emitter.MobWeight weight, int x, int y, CrowdSizes.Tier sizeTier) {
        try {
            Entity entity = YsmClientModels.isModelRow(weight.id)
                    ? YsmClientModels.instance("ysm-preview", 0, weight.id, "")
                    : AppearanceModes.preview(weight);
            if (entity == null) return false;
            long now = System.currentTimeMillis();
            float spin = (now % 5000L) * (360.0f / 5000.0f);
            gg.enableScissor(x + 2, y + 15, x + previewWidth - 2, y + listHeight - 2);
            try {
                float scale = 13.5f * Math.min(1.18f, sizeTier.scaleFactor());
                ModelPreview.entity(gg, entity, x + previewWidth / 2.0, y + listHeight - 8.0, scale, spin, now);
            } finally {
                gg.disableScissor();
            }
            return true;
        } catch (RuntimeException | LinkageError failure) {
            System.getLogger("Bustling").log(System.Logger.Level.WARNING,
                    "Could not preview entity " + weight.id, failure);
            return false;
        }
    }
}
