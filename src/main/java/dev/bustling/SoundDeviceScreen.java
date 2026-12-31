package dev.bustling;

import static dev.bustling.Texts.tr;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Configuration screen for the Sound Field Device v3 (Basic / Living Soundscape / Advanced & Presets tabs + live diagnostics). */
public final class SoundDeviceScreen extends UiScreen {
    private static final int ACCENT = 0x45D6C8;
    private static final int NIGHT_ACCENT = 0x7A9DF0;
    private static final int ALERT_ACCENT = 0xE8825A;
    private static final int EVENT_ACCENT = 0xD4B059;
    private static final int FALLBACK_ACCENT = 0x7BC98F;
    private static final int ROW_H = 16;

    private static final String[] SCHEDULES = {
            SoundDeviceData.SCHED_ALWAYS,
            SoundDeviceData.SCHED_DAY,
            SoundDeviceData.SCHED_NIGHT,
            SoundDeviceData.SCHED_DAWN,
            SoundDeviceData.SCHED_DUSK,
            SoundDeviceData.SCHED_RAIN,
            SoundDeviceData.SCHED_CLEAR,
            SoundDeviceData.SCHED_THUNDER
    };

    private static final String[] LAYERS = {
            SoundDeviceData.LAYER_GROUND,
            SoundDeviceData.LAYER_HIGH,
            SoundDeviceData.LAYER_MIXED
    };

    private final String emitterId;
    private final Screen parent;

    // Left sound catalog widgets
    private UiButton tabAll, tabBuiltin, tabCustom, tabVanilla;
    private UiButton slotMainBtn, slotNightBtn, slotAlertBtn, slotEventsBtn;
    private UiButton openFolderBtn, refreshBtn;
    private EditBox searchBox;

    // Right panel sub-tabs (0=Basic, 1=Soundscape, 2=Advanced & Presets)
    private UiButton subBasicBtn, subEcoBtn, subAdvBtn;

    // Core tab (rightTab == 0)
    private UiButton modeLoopBtn, modeOnceBtn;
    private UiButton spaceEnvBtn, space3dBtn, spaceZoneBtn;
    private UiButton occlusionBtn, redstoneBtn, previewBtn, triggerBtn;
    private UiValue radiusVal, volumeVal;

    // Soundscape tab (rightTab == 1)
    private UiButton scheduleBtn, crowdLinkBtn, reverbBtn;
    private UiButton nightSlotBtn, alertSlotBtn, eventsSlotBtn, layerBtn;
    private UiValue intervalVal;

    // Advanced & Presets tab (rightTab == 2)
    private UiButton presetPrevBtn, presetNameBtn, presetApplyBtn;
    private UiValue pitchVal;
    private UiButton directionalBtn, redstoneModeBtn, fallbackSlotBtn;
    private EditBox channelBox;

    private UiRect leftCard = UiRect.EMPTY;
    private UiRect rightCard = UiRect.EMPTY;
    private UiRect listRect = UiRect.EMPTY;
    private UiRect footerRule = UiRect.EMPTY;
    private UiRect footerRect = UiRect.EMPTY;
    private UiRect[] rightRows = new UiRect[0];
    private int valueWidth = 56;

    private int filterMode = 0;  // 0=all, 1=builtin, 2=custom, 3=vanilla
    private int pickTarget = 0;  // 0=main, 1=alert, 2=events, 3=night, 4=fallback
    private int rightTab = 0;    // 0=basic, 1=soundscape, 2=advanced/presets
    private int presetIndex = 0;
    private int scrollOffset = 0;
    private String lastPickedEventId = "";
    private List<SoundDevicePlayer.SoundEntry> filtered = List.of();
    private CrowdData.Emitter displayed;
    private boolean updatingChannelBox;
    private boolean channelDirty;
    private SoundDevicePlayer.LiveDiag lastDiag;
    private long nextDiagAt;

    private SoundDeviceScreen(String emitterId, Screen parent) {
        super(tr("sound_device.title"));
        this.emitterId = emitterId;
        this.parent = parent;
    }

    public static void open(String emitterId) {
        open(emitterId, null);
    }

    static void open(String emitterId, Screen parent) {
        SoundDevicePlayer.prepareCatalog();
        Minecraft.getInstance().setScreen(new SoundDeviceScreen(emitterId, parent));
    }

    @Override protected String titleText() {
        CrowdData.Emitter e = emitter();
        String code = SoundDeviceData.nodeLabel(e);
        return code.isEmpty() ? tr("sound_device.title") : tr("sound_device.title_node", code);
    }

    @Override
    protected int addHeaderTools(int x) {
        addHeaderButton(x, 79, tr("sound_hub.title"), () -> {
            CrowdData.Emitter e = emitter();
            String ch = e != null && !SoundDeviceData.channel(e).isEmpty()
                    ? SoundDeviceData.channel(e) : SoundDeviceClient.activeChannel();
            SoundDevicePlayer.stopPreview();
            if (parent instanceof SoundFieldHubScreen hub) {
                hub.returnFromDetail(e == null ? "" : SoundDeviceData.channel(e), emitterId);
            } else {
                SoundFieldHubScreen.open(this, ch);
            }
        });
        return x - 18;
    }

    @Override protected Screen parentScreen() { return parent; }
    @Override protected int nominalWidth() { return 392; }
    @Override protected int nominalHeight() { return 248; }
    @Override protected int accentColor() {
        CrowdData.Emitter e = emitter();
        return e != null && !SoundDeviceData.channel(e).isEmpty()
                ? SoundDeviceData.channelColor(e.soundChannel) : ACCENT;
    }
    @Override protected String backgroundMode() { return "diffuser"; }
    @Override protected int titleIcon() { return 79; }
    @Override protected boolean canReset() { return emitter() != null; }
    @Override protected String resetLockReason() { return tr("device.sync_wait"); }

    private CrowdData.Emitter emitter() {
        for (CrowdData.Emitter e : CrowdData.EMITTERS) {
            if (SoundDeviceData.isSoundDevice(e) && emitterId.equals(e.id)) return e;
        }
        return null;
    }

    @Override
    protected void resetDefaults() {
        CrowdData.Emitter e = emitter();
        if (e == null) return;
        SoundDevicePlayer.stopPreview();
        SoundDeviceData.reset(e);
        if (ClientCrowdStore.supportsDevicePower() && Boolean.TRUE.equals(e.redstoneControlled)) {
            e.redstoneControlled = false;
        }
        CrowdData.save();
    }

    @Override
    public void removed() {
        finishChannelEdit(true);
        SoundDevicePlayer.stopPreview();
        super.removed();
    }

    @Override
    protected void buildWidgets() {
        finishChannelEdit(true);
        UiRect area = bodyRect;
        footerRect = area.bottomSlice(13);
        area = area.trimBottom(13, UiMetrics.GAP_TIGHT);
        footerRule = area.bottomSlice(2);
        area = area.trimBottom(2, UiMetrics.GAP_TIGHT);

        int leftW = Math.max(156, (int) Math.round(area.w() * 0.54));
        leftCard = new UiRect(area.x(), area.y(), leftW, area.h());
        rightCard = new UiRect(area.x() + leftW + UiMetrics.GAP, area.y(),
                Math.max(112, area.w() - leftW - UiMetrics.GAP), area.h());

        // Left column: source tabs + 4 target slot tabs + search box + scrollable list + folder/refresh
        UiRect leftInner = leftCard.inset(UiMetrics.PAD_COMPACT);
        UiRect filterBar = leftInner.topSlice(UiMetrics.TAB_H);
        UiRect[] filterCols = filterBar.columns(4, UiMetrics.GAP_TIGHT);
        tabAll = addRenderableWidget(new UiButton(filterCols[0].x(), filterCols[0].y(), filterCols[0].w(), filterCols[0].h(),
                tr("sound_device.filter_all"), -1, UiButton.Style.TAB, () -> setFilter(0)).accent(ACCENT));
        tabBuiltin = addRenderableWidget(new UiButton(filterCols[1].x(), filterCols[1].y(), filterCols[1].w(), filterCols[1].h(),
                tr("sound_device.filter_builtin"), -1, UiButton.Style.TAB, () -> setFilter(1)).accent(ACCENT));
        tabCustom = addRenderableWidget(new UiButton(filterCols[2].x(), filterCols[2].y(), filterCols[2].w(), filterCols[2].h(),
                tr("sound_device.filter_custom"), -1, UiButton.Style.TAB, () -> setFilter(2)).accent(ACCENT));
        tabVanilla = addRenderableWidget(new UiButton(filterCols[3].x(), filterCols[3].y(), filterCols[3].w(), filterCols[3].h(),
                tr("sound_device.filter_vanilla"), -1, UiButton.Style.TAB, () -> setFilter(3)).accent(ACCENT));

        UiRect restLeft = leftInner.trimTop(UiMetrics.TAB_H, UiMetrics.GAP_TIGHT);
        UiRect slotBar = restLeft.topSlice(UiMetrics.TAB_H);
        UiRect[] slotCols = slotBar.columns(4, UiMetrics.GAP_TIGHT);
        slotMainBtn = addRenderableWidget(new UiButton(slotCols[0].x(), slotCols[0].y(), slotCols[0].w(), slotCols[0].h(),
                tr("sound_device.slot_main"), -1, UiButton.Style.TAB, () -> setPickTarget(0))
                .accent(ACCENT).tip(tr("sound_device.slot_main_tip")));
        slotNightBtn = addRenderableWidget(new UiButton(slotCols[1].x(), slotCols[1].y(), slotCols[1].w(), slotCols[1].h(),
                tr("sound_device.slot_night"), -1, UiButton.Style.TAB, () -> setPickTarget(3))
                .accent(NIGHT_ACCENT).tip(tr("sound_device.slot_night_tip")));
        slotAlertBtn = addRenderableWidget(new UiButton(slotCols[2].x(), slotCols[2].y(), slotCols[2].w(), slotCols[2].h(),
                tr("sound_device.slot_alert"), -1, UiButton.Style.TAB, () -> setPickTarget(1))
                .accent(ALERT_ACCENT).tip(tr("sound_device.slot_alert_tip")));
        slotEventsBtn = addRenderableWidget(new UiButton(slotCols[3].x(), slotCols[3].y(), slotCols[3].w(), slotCols[3].h(),
                tr("sound_device.slot_events"), -1, UiButton.Style.TAB, () -> setPickTarget(2))
                .accent(EVENT_ACCENT).tip(tr("sound_device.events_tip")));

        restLeft = restLeft.trimTop(UiMetrics.TAB_H, UiMetrics.GAP_TIGHT);
        UiRect searchRow = restLeft.topSlice(UiMetrics.ROW_H_COMPACT);
        String prevQuery = searchBox == null ? "" : searchBox.getValue();
        searchBox = new DeskInput(PanelSkin.font(), searchRow.x(), searchRow.y(), searchRow.w(), searchRow.h(),
                Component.literal(tr("sound_device.search")));
        searchBox.setMaxLength(64);
        searchBox.setHint(Component.empty());
        searchBox.setValue(prevQuery);
        searchBox.setResponder(text -> {
            scrollOffset = 0;
            rebuildList();
        });
        addRenderableWidget(searchBox);
        Desk.fieldAt(searchBox, searchRow.x(), searchRow.y(), searchRow.w(), searchRow.h(), true);

        restLeft = restLeft.trimTop(UiMetrics.ROW_H_COMPACT, UiMetrics.GAP_TIGHT);
        UiRect bottomBtns = restLeft.bottomSlice(UiMetrics.ROW_H_COMPACT);
        int refreshW = 46;
        int folderW = Math.max(58, bottomBtns.w() - refreshW - UiMetrics.GAP_TIGHT);
        openFolderBtn = addRenderableWidget(new UiButton(bottomBtns.x(), bottomBtns.y(), folderW, bottomBtns.h(),
                tr("sound_device.open_folder"), -1, UiButton.Style.BUTTON, () -> {
                    Util.getPlatform().openFile((SoundDevicePlayer.ensureSoundsDir()).toFile());
                }).accent(ACCENT).tip(tr("sound_device.open_folder_tip")));
        refreshBtn = addRenderableWidget(new UiButton(bottomBtns.x() + folderW + UiMetrics.GAP_TIGHT, bottomBtns.y(), refreshW, bottomBtns.h(),
                tr("sound_device.refresh"), -1, UiButton.Style.BUTTON, () -> {
                    SoundDevicePlayer.reloadCatalog();
                    rebuildList();
                    ToolSounds.step(true);
                }).accent(ACCENT).tip(tr("sound_device.refresh_tip")));
        listRect = restLeft.trimBottom(UiMetrics.ROW_H_COMPACT, UiMetrics.GAP_TIGHT);

        // Right column: [基础] | [生态] | [进阶] sub-tabs + 6 tidy rows
        UiRect rightInner = rightCard.inset(UiMetrics.PAD_COMPACT);
        boolean compact = rightInner.w() < 150;
        UiButton.Style toggleStyle = compact ? UiButton.Style.BUTTON : UiButton.Style.ROW;
        UiRect subBar = rightInner.topSlice(UiMetrics.TAB_H);
        UiRect[] subCols = subBar.columns(3, UiMetrics.GAP_TIGHT);
        subBasicBtn = addRenderableWidget(new UiButton(subCols[0].x(), subCols[0].y(), subCols[0].w(), subCols[0].h(),
                tr("sound_device.tab_basic"), -1, UiButton.Style.TAB, () -> switchRightTab(0)).accent(ACCENT));
        subEcoBtn = addRenderableWidget(new UiButton(subCols[1].x(), subCols[1].y(), subCols[1].w(), subCols[1].h(),
                tr("sound_device.tab_eco"), -1, UiButton.Style.TAB, () -> switchRightTab(1)).accent(ACCENT));
        subAdvBtn = addRenderableWidget(new UiButton(subCols[2].x(), subCols[2].y(), subCols[2].w(), subCols[2].h(),
                tr("sound_device.tab_adv"), -1, UiButton.Style.TAB, () -> switchRightTab(2)).accent(ACCENT));

        UiRect rightBody = rightInner.trimTop(UiMetrics.TAB_H, UiMetrics.GAP_TIGHT);
        rightRows = rightBody.rows(6, UiMetrics.GAP_TIGHT);
        valueWidth = Compat1201.clamp(rightBody.w() - 56, 48, 66);

        // Reset tab-specific references
        modeLoopBtn = modeOnceBtn = spaceEnvBtn = space3dBtn = spaceZoneBtn = null;
        occlusionBtn = redstoneBtn = previewBtn = triggerBtn = null;
        radiusVal = volumeVal = null;
        scheduleBtn = crowdLinkBtn = reverbBtn = nightSlotBtn = alertSlotBtn = eventsSlotBtn = layerBtn = null;
        intervalVal = null;
        presetPrevBtn = presetNameBtn = presetApplyBtn = directionalBtn = redstoneModeBtn = fallbackSlotBtn = null;
        pitchVal = null;
        channelBox = null;

        if (rightTab == 0) {
            // Row 0: [循环] [单次]
            UiRect[] modeCols = rightRows[0].columns(2, UiMetrics.GAP_TIGHT);
            int mH = Math.min(UiMetrics.ROW_H, Math.max(14, rightRows[0].h()));
            int mY = rightRows[0].y() + (rightRows[0].h() - mH) / 2;
            modeLoopBtn = addRenderableWidget(new UiButton(modeCols[0].x(), mY, modeCols[0].w(), mH,
                    tr("sound_device.mode_loop"), -1, UiButton.Style.TAB, () -> setMode(SoundDeviceData.MODE_LOOP))
                    .accent(ACCENT).tip(tr("sound_device.mode_loop_tip")));
            modeOnceBtn = addRenderableWidget(new UiButton(modeCols[1].x(), mY, modeCols[1].w(), mH,
                    tr("sound_device.mode_once"), -1, UiButton.Style.TAB, () -> setMode(SoundDeviceData.MODE_ONCE))
                    .accent(ACCENT).tip(tr("sound_device.mode_once_tip")));

            // Row 1: [包络] [3D] [区域]
            UiRect[] spCols = rightRows[1].columns(3, UiMetrics.GAP_TIGHT);
            int sH = Math.min(UiMetrics.ROW_H, Math.max(14, rightRows[1].h()));
            int sY = rightRows[1].y() + (rightRows[1].h() - sH) / 2;
            spaceEnvBtn = addRenderableWidget(new UiButton(spCols[0].x(), sY, spCols[0].w(), sH,
                    tr("sound_device.space_envelope"), -1, UiButton.Style.TAB, () -> setSpace(SoundDeviceData.SPACE_ENVELOPE))
                    .accent(ACCENT).tip(tr("sound_device.space_envelope_tip")));
            space3dBtn = addRenderableWidget(new UiButton(spCols[1].x(), sY, spCols[1].w(), sH,
                    tr("sound_device.space_point3d"), -1, UiButton.Style.TAB, () -> setSpace(SoundDeviceData.SPACE_POINT3D))
                    .accent(ACCENT).tip(tr("sound_device.space_point3d_tip")));
            spaceZoneBtn = addRenderableWidget(new UiButton(spCols[2].x(), sY, spCols[2].w(), sH,
                    tr("sound_device.space_zone"), -1, UiButton.Style.TAB, () -> setSpace(SoundDeviceData.SPACE_ZONE))
                    .accent(ACCENT).tip(tr("sound_device.space_zone_tip")));

            // Row 2: Radius
            radiusVal = addValue(rightRows[2], SoundDeviceData.MIN_RADIUS, SoundDeviceData.MAX_RADIUS, 2.0, 0,
                    () -> {
                        CrowdData.Emitter e = emitter();
                        return e == null ? SoundDeviceData.RESET_RADIUS : SoundDeviceData.radius(e);
                    },
                    v -> {
                        CrowdData.Emitter e = emitter();
                        if (e == null || displayed != e) return;
                        e.soundRadius = v;
                        SoundDeviceData.refresh(e);
                        CrowdData.save();
                    }, tr("sound_device.radius_tip"));

            // Row 3: Base volume %
            volumeVal = addValue(rightRows[3], 0.0, 100.0, 5.0, 0,
                    () -> {
                        CrowdData.Emitter e = emitter();
                        return e == null ? 100.0 : Math.round(SoundDeviceData.baseVolume(e) * 100.0);
                    },
                    v -> {
                        CrowdData.Emitter e = emitter();
                        if (e == null || displayed != e) return;
                        e.soundVolume = Compat1201.clamp(v / 100.0, 0.0, 1.0);
                        saveAndSyncChannel(e, false);
                    }, tr("sound_device.volume_tip"));

            // Row 4: [隔墙闷音] + [红石控制]
            UiRect[] togCols = rightRows[4].columns(2, UiMetrics.GAP_TIGHT);
            int tH = Math.min(UiMetrics.ROW_H, Math.max(14, rightRows[4].h()));
            int tY = rightRows[4].y() + (rightRows[4].h() - tH) / 2;
            occlusionBtn = addRenderableWidget(new UiButton(togCols[0].x(), tY, togCols[0].w(), tH,
                    compact ? tr("sound_hub.occ_short") : tr("sound_device.occlusion"), -1, toggleStyle, false, !compact, this::toggleOcclusion)
                    .accent(ACCENT).tip(tr("sound_device.occlusion_tip")));
            redstoneBtn = addRenderableWidget(new UiButton(togCols[1].x(), tY, togCols[1].w(), tH,
                    compact ? tr("sound_compact.redstone") : tr("device.redstone"), -1, toggleStyle, false, !compact, this::toggleRedstone)
                    .accent(ACCENT).tip(tr("sound_device.redstone_tip")));

            // Row 5: Preview + Trigger
            UiRect[] actCols = rightRows[5].columns(2, UiMetrics.GAP_TIGHT);
            int aH = Math.min(UiMetrics.ROW_H, Math.max(14, rightRows[5].h()));
            int aY = rightRows[5].y() + (rightRows[5].h() - aH) / 2;
            previewBtn = addRenderableWidget(new UiButton(actCols[0].x(), aY, actCols[0].w(), aH,
                    tr("sound_device.preview"), -1, UiButton.Style.BUTTON, this::togglePreview)
                    .accent(ACCENT).tip(tr("sound_device.preview_tip")));
            triggerBtn = addRenderableWidget(new UiButton(actCols[1].x(), aY, actCols[1].w(), aH,
                    tr("sound_device.trigger"), -1, UiButton.Style.BUTTON, this::triggerDevice)
                    .accent(ACCENT).tip(tr("sound_device.trigger_tip")));
        } else if (rightTab == 1) {
            // Eco Tab (rightTab == 1)
            int rH0 = Math.min(UiMetrics.ROW_H, Math.max(14, rightRows[0].h()));
            scheduleBtn = addRenderableWidget(new UiButton(rightRows[0].x(), rightRows[0].y() + (rightRows[0].h() - rH0) / 2,
                    rightRows[0].w(), rH0, tr("sound_device.sched_always"), -1, UiButton.Style.BUTTON, this::cycleSchedule)
                    .accent(ACCENT).tip(tr("sound_device.schedule_tip")));

            // Row 1: [人流联动] + [空间混响]
            UiRect[] ecoTogs = rightRows[1].columns(2, UiMetrics.GAP_TIGHT);
            int rH1 = Math.min(UiMetrics.ROW_H, Math.max(14, rightRows[1].h()));
            int rY1 = rightRows[1].y() + (rightRows[1].h() - rH1) / 2;
            crowdLinkBtn = addRenderableWidget(new UiButton(ecoTogs[0].x(), rY1, ecoTogs[0].w(), rH1,
                    compact ? tr("sound_hub.crowd_short") : tr("sound_device.crowd_link_short"), -1, toggleStyle, false, !compact, this::toggleCrowdLink)
                    .accent(ACCENT).tip(tr("sound_device.crowd_link_tip")));
            reverbBtn = addRenderableWidget(new UiButton(ecoTogs[1].x(), rY1, ecoTogs[1].w(), rH1,
                    compact ? tr("sound_hub.rev_short") : tr("sound_device.reverb"), -1, toggleStyle, false, !compact, this::toggleReverb)
                    .accent(ACCENT).tip(tr("sound_device.reverb_tip")));

            // Row 2: Night dual-track slot
            int rH2 = Math.min(UiMetrics.ROW_H, Math.max(14, rightRows[2].h()));
            nightSlotBtn = addRenderableWidget(new UiButton(rightRows[2].x(), rightRows[2].y() + (rightRows[2].h() - rH2) / 2,
                    rightRows[2].w(), rH2, tr("sound_device.night_none"), -1, UiButton.Style.BUTTON, () -> setPickTarget(3))
                    .accent(NIGHT_ACCENT).tip(tr("sound_device.night_tip")));

            // Row 3: Alert / combat track slot
            int rH3 = Math.min(UiMetrics.ROW_H, Math.max(14, rightRows[3].h()));
            alertSlotBtn = addRenderableWidget(new UiButton(rightRows[3].x(), rightRows[3].y() + (rightRows[3].h() - rH3) / 2,
                    rightRows[3].w(), rH3, tr("sound_device.alert_none"), -1, UiButton.Style.BUTTON, () -> setPickTarget(1))
                    .accent(ALERT_ACCENT).tip(tr("sound_device.alert_tip")));

            // Row 4: Random events slot + height layer cycle
            int rH4 = Math.min(UiMetrics.ROW_H, Math.max(14, rightRows[4].h()));
            int rY4 = rightRows[4].y() + (rightRows[4].h() - rH4) / 2;
            int layerW = Math.min(54, Math.max(42, rightRows[4].w() / 3));
            int evW = Math.max(48, rightRows[4].w() - layerW - UiMetrics.GAP_TIGHT);
            eventsSlotBtn = addRenderableWidget(new UiButton(rightRows[4].x(), rY4, evW, rH4,
                    tr("sound_device.events_count", 0, SoundDeviceData.MAX_EVENT_SOUNDS), -1,
                    UiButton.Style.BUTTON, () -> setPickTarget(2))
                    .accent(EVENT_ACCENT).tip(tr("sound_device.events_tip")));
            layerBtn = addRenderableWidget(new UiButton(rightRows[4].x() + evW + UiMetrics.GAP_TIGHT, rY4, layerW, rH4,
                    tr("sound_device.layer_ground"), -1, UiButton.Style.BUTTON, this::cycleLayer)
                    .accent(EVENT_ACCENT).tip(tr("sound_device.layer_tip")));

            // Row 5: Event interval (s)
            intervalVal = addValue(rightRows[5], SoundDeviceData.MIN_EVENT_INTERVAL, SoundDeviceData.MAX_EVENT_INTERVAL, 1.0, 0,
                    () -> {
                        CrowdData.Emitter e = emitter();
                        return e == null ? SoundDeviceData.DEFAULT_EVENT_INTERVAL : SoundDeviceData.eventIntervalSeconds(e);
                    },
                    v -> {
                        CrowdData.Emitter e = emitter();
                        if (e == null || displayed != e) return;
                        e.soundEventInterval = v;
                        saveAndSyncChannel(e, false);
                    }, tr("sound_device.interval_tip"));
        } else {
            // Advanced & Presets Tab (rightTab == 2)
            // Row 0: [<] [Preset Name] [套用]
            int rH0 = Math.min(UiMetrics.ROW_H, Math.max(14, rightRows[0].h()));
            int rY0 = rightRows[0].y() + (rightRows[0].h() - rH0) / 2;
            int navW = 16;
            int applyW = 34;
            int midW = Math.max(48, rightRows[0].w() - navW - applyW - UiMetrics.GAP_TIGHT * 2);
            presetPrevBtn = addRenderableWidget(new UiButton(rightRows[0].x(), rY0, navW, rH0,
                    "<", -1, UiButton.Style.BUTTON, () -> stepPreset(-1))
                    .accent(ACCENT).tip(tr("sound_device.preset_cycle_tip")));
            presetNameBtn = addRenderableWidget(new UiButton(rightRows[0].x() + navW + UiMetrics.GAP_TIGHT, rY0, midW, rH0,
                    "", -1, UiButton.Style.BUTTON, () -> stepPreset(1))
                    .accent(ACCENT).tip(tr("sound_device.preset_cycle_tip")));
            presetApplyBtn = addRenderableWidget(new UiButton(rightRows[0].right() - applyW, rY0, applyW, rH0,
                    tr("sound_device.preset_apply"), -1, UiButton.Style.BUTTON, this::applySelectedPreset)
                    .accent(ACCENT).tip(tr("sound_device.preset_apply_tip")));

            // Row 1: Pitch multiplier (0.50 - 2.00)
            pitchVal = addValue(rightRows[1], SoundDeviceData.MIN_PITCH, SoundDeviceData.MAX_PITCH, 0.05, 2,
                    () -> {
                        CrowdData.Emitter e = emitter();
                        return e == null ? SoundDeviceData.RESET_PITCH : SoundDeviceData.basePitch(e);
                    },
                    v -> {
                        CrowdData.Emitter e = emitter();
                        if (e == null || displayed != e) return;
                        e.soundPitch = v;
                        saveAndSyncChannel(e, false);
                    }, tr("sound_device.pitch_tip"));

            // Row 2: [定向声锥] + [红石：音量/档位]
            UiRect[] advCols = rightRows[2].columns(2, UiMetrics.GAP_TIGHT);
            int rH2 = Math.min(UiMetrics.ROW_H, Math.max(14, rightRows[2].h()));
            int rY2 = rightRows[2].y() + (rightRows[2].h() - rH2) / 2;
            directionalBtn = addRenderableWidget(new UiButton(advCols[0].x(), rY2, advCols[0].w(), rH2,
                    compact ? tr("sound_compact.direction") : tr("sound_device.directional"), -1, toggleStyle, false, !compact, this::toggleDirectional)
                    .accent(ACCENT).tip(tr("sound_device.directional_tip")));
            redstoneModeBtn = addRenderableWidget(new UiButton(advCols[1].x(), rY2, advCols[1].w(), rH2,
                    tr("sound_device.rs_volume"), -1, UiButton.Style.BUTTON, this::toggleRedstoneMode)
                    .accent(ACCENT).tip(tr("sound_device.rs_mode_tip")));

            // Row 3: Multiplayer fallback sound slot
            int rH3 = Math.min(UiMetrics.ROW_H, Math.max(14, rightRows[3].h()));
            fallbackSlotBtn = addRenderableWidget(new UiButton(rightRows[3].x(), rightRows[3].y() + (rightRows[3].h() - rH3) / 2,
                    rightRows[3].w(), rH3, tr("sound_device.fallback_none"), -1, UiButton.Style.BUTTON, () -> setPickTarget(4))
                    .accent(FALLBACK_ACCENT).tip(tr("sound_device.fallback_tip")));

            // Row 4: Same-channel merging input
            UiRect chRow = rightRows[4];
            int chW = Math.max(54, chRow.w() - 50);
            int chH = Math.min(UiMetrics.ROW_H_COMPACT, Math.max(13, chRow.h()));
            int chY = chRow.y() + (chRow.h() - chH) / 2;
            channelBox = new DeskInput(PanelSkin.font(), chRow.right() - chW, chY, chW, chH,
                    Component.literal(tr("sound_device.channel")));
            channelBox.setMaxLength(32);
            channelBox.setHint(Component.empty());
            CrowdData.Emitter cur = emitter();
            updatingChannelBox = true;
            channelBox.setValue(cur == null ? "" : SoundDeviceData.channel(cur));
            updatingChannelBox = false;
            channelBox.setResponder(text -> {
                if (!updatingChannelBox) channelDirty = true;
            });
            addRenderableWidget(channelBox);
            Desk.fieldAt(channelBox, chRow.right() - chW, chY, chW, chH, true);
            // Row 5 in Advanced tab displays live room/channel/crowd telemetry text in drawContent()
        }

        rebuildList();
        syncControls();
    }

    // A partial name such as "A" in "Atrium" must never inherit channel A or save over the node.
    private void finishChannelEdit(boolean commit) {
        if (channelBox == null || !channelDirty) return;
        channelDirty = false;
        CrowdData.Emitter e = emitter();
        if (e == null) return;
        String clean = SoundDeviceData.sanitizeChannel(channelBox.getValue());
        if (commit && !clean.equals(SoundDeviceData.channel(e))) {
            SoundDevicePlayer.stopPreview();
            SoundDeviceData.assignChannelAndNumber(CrowdData.EMITTERS, e, clean, true);
            nextDiagAt = 0L;
            CrowdData.save();
        }
        updatingChannelBox = true;
        channelBox.setValue(SoundDeviceData.channel(e));
        updatingChannelBox = false;
    }

    private void switchRightTab(int next) {
        if (rightTab == next) return;
        rightTab = next;
        setFocused(null);
        clearWidgets();
        init();
        ToolSounds.step(true);
    }

    private void setPickTarget(int target) {
        pickTarget = target;
        ToolSounds.step(true);
    }

    private UiValue addValue(UiRect row, double min, double max, double step, int decimals,
                             java.util.function.DoubleSupplier get, java.util.function.DoubleConsumer set, String tip) {
        int h = Math.min(UiMetrics.ROW_H, Math.max(13, row.h()));
        int y = row.y() + (row.h() - h) / 2;
        UiValue val = new UiValue(row.right() - valueWidth, y, valueWidth, h, min, max, step, get, set, decimals, valueWidth < 58)
                .tip(tip);
        return addRenderableWidget(val);
    }

    private void setFilter(int mode) {
        filterMode = mode;
        scrollOffset = 0;
        rebuildList();
    }

    private void saveAndSyncChannel(CrowdData.Emitter e, boolean syncRadius) {
        SoundDeviceData.refresh(e);
        if (!SoundDeviceData.channel(e).isEmpty()) {
            SoundDeviceData.syncChannelPeers(CrowdData.EMITTERS, e, syncRadius);
        }
        CrowdData.save();
    }

    private void setMode(String mode) {
        CrowdData.Emitter e = emitter();
        if (e == null) return;
        e.soundMode = mode;
        saveAndSyncChannel(e, false);
        ToolSounds.step(true);
    }

    private void setSpace(String space) {
        CrowdData.Emitter e = emitter();
        if (e == null) return;
        e.soundSpace = space;
        saveAndSyncChannel(e, false);
        ToolSounds.step(true);
    }

    private void toggleOcclusion() {
        CrowdData.Emitter e = emitter();
        if (e == null) return;
        e.soundOcclusion = !SoundDeviceData.occlusionEnabled(e);
        saveAndSyncChannel(e, false);
        ToolSounds.step(Boolean.TRUE.equals(e.soundOcclusion));
    }

    private void toggleReverb() {
        CrowdData.Emitter e = emitter();
        if (e == null) return;
        e.soundReverb = !SoundDeviceData.reverbEnabled(e);
        saveAndSyncChannel(e, false);
        ToolSounds.step(Boolean.TRUE.equals(e.soundReverb));
    }

    private void toggleDirectional() {
        CrowdData.Emitter e = emitter();
        if (e == null) return;
        e.soundDirectional = !SoundDeviceData.directionalEnabled(e);
        saveAndSyncChannel(e, false);
        ToolSounds.step(Boolean.TRUE.equals(e.soundDirectional));
    }

    private void toggleRedstone() {
        CrowdData.Emitter e = emitter();
        if (e == null || !ClientCrowdStore.supportsDevicePower()) return;
        e.redstoneControlled = !Boolean.TRUE.equals(e.redstoneControlled);
        SoundDeviceData.refresh(e);
        CrowdData.save();
    }

    private void toggleRedstoneMode() {
        CrowdData.Emitter e = emitter();
        if (e == null) return;
        boolean isTiered = SoundDeviceData.REDSTONE_TIERED.equals(SoundDeviceData.redstoneMode(e));
        e.soundRedstoneMode = isTiered ? SoundDeviceData.REDSTONE_VOLUME : SoundDeviceData.REDSTONE_TIERED;
        saveAndSyncChannel(e, false);
        ToolSounds.step(!isTiered);
    }

    private void cycleSchedule() {
        CrowdData.Emitter e = emitter();
        if (e == null) return;
        String cur = SoundDeviceData.schedule(e);
        int idx = 0;
        for (int i = 0; i < SCHEDULES.length; i++) {
            if (SCHEDULES[i].equals(cur)) { idx = i; break; }
        }
        e.soundSchedule = SCHEDULES[(idx + 1) % SCHEDULES.length];
        saveAndSyncChannel(e, false);
        ToolSounds.step(true);
    }

    private void cycleLayer() {
        CrowdData.Emitter e = emitter();
        if (e == null) return;
        String cur = SoundDeviceData.sprinkleLayer(e);
        int idx = 0;
        for (int i = 0; i < LAYERS.length; i++) {
            if (LAYERS[i].equals(cur)) { idx = i; break; }
        }
        e.soundSprinkleLayer = LAYERS[(idx + 1) % LAYERS.length];
        saveAndSyncChannel(e, false);
        ToolSounds.step(true);
    }

    private void toggleCrowdLink() {
        CrowdData.Emitter e = emitter();
        if (e == null) return;
        e.soundCrowdLink = !SoundDeviceData.crowdLinked(e);
        saveAndSyncChannel(e, false);
        ToolSounds.step(Boolean.TRUE.equals(e.soundCrowdLink));
    }

    private void stepPreset(int delta) {
        int n = SoundDeviceData.PRESETS.size();
        if (n <= 0) return;
        presetIndex = Math.floorMod(presetIndex + delta, n);
        ToolSounds.step(true);
    }

    private void applySelectedPreset() {
        CrowdData.Emitter e = emitter();
        if (e == null || SoundDeviceData.PRESETS.isEmpty()) return;
        SoundDeviceData.ScenePreset preset = SoundDeviceData.PRESETS.get(Math.floorMod(presetIndex, SoundDeviceData.PRESETS.size()));
        SoundDevicePlayer.stopPreview();
        String existingCh = SoundDeviceData.channel(e);
        SoundDeviceData.applyPreset(e, preset.id());
        if (!existingCh.isEmpty()) {
            e.soundChannel = existingCh;
        }
        if (channelBox != null) {
            updatingChannelBox = true;
            channelBox.setValue(SoundDeviceData.channel(e));
            updatingChannelBox = false;
        }
        saveAndSyncChannel(e, true);
        ToolSounds.pasted();
    }

    private void togglePreview() {
        CrowdData.Emitter e = emitter();
        if (e == null) return;
        String fallback = SoundDeviceData.fallbackSoundId(e);
        String rawId = switch (pickTarget) {
            case 1 -> !SoundDeviceData.alertSoundId(e).isEmpty() ? SoundDeviceData.alertSoundId(e) : SoundDeviceData.sanitizeSoundId(e.soundId);
            case 2 -> {
                List<String> evs = SoundDeviceData.eventSounds(e);
                if (!lastPickedEventId.isEmpty() && evs.contains(lastPickedEventId)) yield lastPickedEventId;
                yield !evs.isEmpty() ? Compat1201.first(evs) : SoundDeviceData.sanitizeSoundId(e.soundId);
            }
            case 3 -> !SoundDeviceData.nightSoundId(e).isEmpty() ? SoundDeviceData.nightSoundId(e) : SoundDeviceData.sanitizeSoundId(e.soundId);
            case 4 -> !fallback.isEmpty() ? fallback : SoundDeviceData.sanitizeSoundId(e.soundId);
            default -> SoundDeviceData.sanitizeSoundId(e.soundId);
        };
        if (rawId.isEmpty()) {
            if (!SoundDeviceData.nightSoundId(e).isEmpty()) rawId = SoundDeviceData.nightSoundId(e);
            else if (!SoundDeviceData.eventSounds(e).isEmpty()) rawId = Compat1201.first(SoundDeviceData.eventSounds(e));
            else if (!SoundDeviceData.alertSoundId(e).isEmpty()) rawId = SoundDeviceData.alertSoundId(e);
        }
        String playable = SoundDevicePlayer.resolvePlayableSound(rawId, fallback, null);
        if (playable.isEmpty()) return;
        boolean loopPreview = pickTarget != 2 && SoundDeviceData.isLoop(e);
        SoundDevicePlayer.togglePreview(playable, (float) SoundDeviceData.baseVolume(e),
                loopPreview, SoundDeviceData.effectivePitch(e));
    }

    private void triggerDevice() {
        CrowdData.Emitter e = emitter();
        if (e == null || e.soundId == null || e.soundId.isBlank()) return;
        SoundDevicePlayer.triggerOnce(e);
    }

    private void selectSound(SoundDevicePlayer.SoundEntry entry) {
        if (entry == null) return;
        CrowdData.Emitter e = emitter();
        if (e == null) return;
        if (pickTarget == 3) {
            SoundDevicePlayer.stopPreview();
            e.soundNightId = entry.id().equals(SoundDeviceData.nightSoundId(e)) ? "" : entry.id();
            saveAndSyncChannel(e, false);
            ToolSounds.step(!e.soundNightId.isEmpty());
            return;
        }
        if (pickTarget == 4) {
            SoundDevicePlayer.stopPreview();
            e.soundFallbackId = entry.id().equals(SoundDeviceData.fallbackSoundId(e)) ? "" : entry.id();
            saveAndSyncChannel(e, false);
            ToolSounds.step(!e.soundFallbackId.isEmpty());
            return;
        }
        if (pickTarget == 1) {
            SoundDevicePlayer.stopPreview();
            e.soundAlertId = entry.id().equals(SoundDeviceData.alertSoundId(e)) ? "" : entry.id();
            saveAndSyncChannel(e, false);
            ToolSounds.step(!e.soundAlertId.isEmpty());
            return;
        }
        if (pickTarget == 2) {
            List<String> list = new ArrayList<>(SoundDeviceData.eventSounds(e));
            if (list.contains(entry.id())) {
                list.remove(entry.id());
                ToolSounds.step(false);
            } else if (list.size() < SoundDeviceData.MAX_EVENT_SOUNDS) {
                list.add(entry.id());
                lastPickedEventId = entry.id();
                ToolSounds.step(true);
            } else {
                ToolSounds.remove();
                return;
            }
            e.soundEvents = list.isEmpty() ? null : list;
            saveAndSyncChannel(e, false);
            return;
        }
        boolean wasBlank = e.soundId == null || e.soundId.isBlank();
        if (wasBlank && entry.builtin() && entry.recommendedMode() != null && !entry.recommendedMode().isBlank()) {
            e.soundMode = entry.recommendedMode();
        }
        SoundDevicePlayer.stopPreview();
        e.soundId = entry.id();
        saveAndSyncChannel(e, false);
        ToolSounds.step(true);
    }

    private void rebuildList() {
        String query = searchBox == null ? "" : searchBox.getValue().trim().toLowerCase(Locale.ROOT);
        List<SoundDevicePlayer.SoundEntry> out = new ArrayList<>();
        for (SoundDevicePlayer.SoundEntry entry : SoundDevicePlayer.catalog()) {
            if (filterMode == 1 && !entry.builtin()) continue;
            if (filterMode == 2 && !entry.custom()) continue;
            if (filterMode == 3 && !entry.vanilla()) continue;
            if (!query.isEmpty()) {
                String hay = (entry.displayName() + " " + entry.id() + " " + entry.category()).toLowerCase(Locale.ROOT);
                if (!hay.contains(query)) continue;
            }
            out.add(entry);
        }
        filtered = out;
        int maxScroll = Math.max(0, filtered.size() * ROW_H - Math.max(1, listRect.h() - 4));
        scrollOffset = Compat1201.clamp(scrollOffset, 0, maxScroll);
    }

    private void syncControls() {
        CrowdData.Emitter e = emitter();
        if (channelDirty && channelBox != null && !channelBox.isFocused()) finishChannelEdit(true);
        if (displayed != e) {
            nextDiagAt = 0L;
            cancelFocusedValue();
            if (channelBox != null && !channelBox.isFocused()) {
                updatingChannelBox = true;
                channelBox.setValue(e == null ? "" : SoundDeviceData.channel(e));
                updatingChannelBox = false;
            }
        }
        displayed = e;
        boolean ready = e != null;
        boolean hasSound = ready && ((e.soundId != null && !e.soundId.isBlank())
                || !SoundDeviceData.nightSoundId(e).isEmpty()
                || !SoundDeviceData.alertSoundId(e).isEmpty()
                || !SoundDeviceData.fallbackSoundId(e).isEmpty()
                || !SoundDeviceData.eventSounds(e).isEmpty());
        tabAll.setSelected(filterMode == 0);
        tabBuiltin.setSelected(filterMode == 1);
        tabCustom.setSelected(filterMode == 2);
        tabVanilla.setSelected(filterMode == 3);
        slotMainBtn.setSelected(pickTarget == 0);
        slotNightBtn.setSelected(pickTarget == 3);
        slotAlertBtn.setSelected(pickTarget == 1);
        slotEventsBtn.setSelected(pickTarget == 2);
        int evCount = ready ? SoundDeviceData.eventSounds(e).size() : 0;
        String eventLabel = tr("sound_device.slot_events_n", evCount);
        slotEventsBtn.setLabel(evCount > 0 && Desk.fw(eventLabel) + 4 <= slotEventsBtn.getWidth()
                ? eventLabel : tr("sound_device.slot_events"));
        subBasicBtn.setSelected(rightTab == 0);
        subEcoBtn.setSelected(rightTab == 1);
        subAdvBtn.setSelected(rightTab == 2);

        if (rightTab == 0) {
            boolean loop = SoundDeviceData.isLoop(e);
            modeLoopBtn.setSelected(loop);
            modeOnceBtn.setSelected(!loop);
            modeLoopBtn.lock(!ready, tr("device.sync_wait"));
            modeOnceBtn.lock(!ready, tr("device.sync_wait"));

            String sp = SoundDeviceData.spaceMode(e);
            spaceEnvBtn.setSelected(SoundDeviceData.SPACE_ENVELOPE.equals(sp));
            space3dBtn.setSelected(SoundDeviceData.SPACE_POINT3D.equals(sp));
            spaceZoneBtn.setSelected(SoundDeviceData.SPACE_ZONE.equals(sp));
            spaceEnvBtn.lock(!ready, tr("device.sync_wait"));
            space3dBtn.lock(!ready, tr("device.sync_wait"));
            spaceZoneBtn.lock(!ready, tr("device.sync_wait"));

            radiusVal.lock(!ready, tr("device.sync_wait"));
            volumeVal.lock(!ready, tr("device.sync_wait"));

            occlusionBtn.setSelected(ready && SoundDeviceData.occlusionEnabled(e));
            occlusionBtn.lock(!ready, tr("device.sync_wait"));

            boolean redOn = ready && Boolean.TRUE.equals(e.redstoneControlled);
            redstoneBtn.setSelected(redOn);
            redstoneBtn.lock(!ready || !ClientCrowdStore.supportsDevicePower(),
                    !ready ? tr("device.sync_wait") : tr("device.redstone_unavailable"));

            boolean previewing = SoundDevicePlayer.isPreviewing();
            previewBtn.setLabel(tr(previewing ? "sound_device.stop_preview" : "sound_device.preview"));
            previewBtn.setSelected(previewing);
            previewBtn.lock(!hasSound, tr("sound_device.pick_first"));
            if (rightRows != null && rightRows.length > 5) {
                UiRect actRow = rightRows[5];
                int aH = Math.min(UiMetrics.ROW_H, Math.max(14, actRow.h()));
                int aY = actRow.y() + (actRow.h() - aH) / 2;
                if (loop) {
                    ClientCompat1201.setRect(previewBtn, actRow.w(), aH, actRow.x(), aY);
                    triggerBtn.visible = false;
                } else {
                    UiRect[] actCols = actRow.columns(2, 3);
                    ClientCompat1201.setRect(previewBtn, actCols[0].w(), aH, actCols[0].x(), aY);
                    ClientCompat1201.setRect(triggerBtn, actCols[1].w(), aH, actCols[1].x(), aY);
                    triggerBtn.visible = true;
                }
            }
            triggerBtn.lock(!hasSound, tr("sound_device.pick_first"));
        } else if (rightTab == 1) {
            String sched = SoundDeviceData.schedule(e);
            scheduleBtn.setLabel(tr("sound_device.sched_" + sched));
            scheduleBtn.lock(!ready, tr("device.sync_wait"));

            crowdLinkBtn.setSelected(ready && SoundDeviceData.crowdLinked(e));
            crowdLinkBtn.lock(!ready, tr("device.sync_wait"));
            reverbBtn.setSelected(ready && SoundDeviceData.reverbEnabled(e));
            reverbBtn.lock(!ready, tr("device.sync_wait"));

            String nightId = ready ? SoundDeviceData.nightSoundId(e) : "";
            nightSlotBtn.setLabel(nightId.isEmpty()
                    ? tr("sound_device.night_none")
                    : tr("sound_device.night_set", SoundDevicePlayer.shortLabel(nightId)));
            nightSlotBtn.setSelected(pickTarget == 3 || !nightId.isEmpty());
            nightSlotBtn.lock(!ready, tr("device.sync_wait"));

            String alertId = ready ? SoundDeviceData.alertSoundId(e) : "";
            alertSlotBtn.setLabel(alertId.isEmpty()
                    ? tr("sound_device.alert_none")
                    : tr("sound_device.alert_set", SoundDevicePlayer.shortLabel(alertId)));
            alertSlotBtn.setSelected(pickTarget == 1 || !alertId.isEmpty());
            alertSlotBtn.lock(!ready, tr("device.sync_wait"));

            eventsSlotBtn.setLabel(tr("sound_device.events_count", evCount, SoundDeviceData.MAX_EVENT_SOUNDS));
            eventsSlotBtn.setSelected(pickTarget == 2 || evCount > 0);
            eventsSlotBtn.lock(!ready, tr("device.sync_wait"));

            String layer = SoundDeviceData.sprinkleLayer(e);
            layerBtn.setLabel(tr("sound_device.layer_" + layer));
            layerBtn.lock(!ready, tr("device.sync_wait"));

            intervalVal.lock(!ready, tr("device.sync_wait"));
        } else {
            SoundDeviceData.ScenePreset curPreset = SoundDeviceData.PRESETS.get(Math.floorMod(presetIndex, SoundDeviceData.PRESETS.size()));
            presetNameBtn.setLabel(tr("sound_device.preset_" + curPreset.id()));
            presetPrevBtn.lock(!ready, tr("device.sync_wait"));
            presetNameBtn.lock(!ready, tr("device.sync_wait"));
            presetApplyBtn.lock(!ready, tr("device.sync_wait"));

            pitchVal.lock(!ready, tr("device.sync_wait"));

            boolean is3d = ready && SoundDeviceData.SPACE_POINT3D.equals(SoundDeviceData.spaceMode(e));
            directionalBtn.setSelected(ready && SoundDeviceData.directionalEnabled(e));
            directionalBtn.lock(!ready || !is3d, !ready ? tr("device.sync_wait") : tr("sound_device.directional_need_3d"));

            boolean tiered = ready && SoundDeviceData.REDSTONE_TIERED.equals(SoundDeviceData.redstoneMode(e));
            redstoneModeBtn.setLabel(tr(tiered ? "sound_device.rs_tiered" : "sound_device.rs_volume"));
            redstoneModeBtn.setSelected(tiered);
            redstoneModeBtn.lock(!ready, tr("device.sync_wait"));

            String fbId = ready ? SoundDeviceData.fallbackSoundId(e) : "";
            fallbackSlotBtn.setLabel(fbId.isEmpty()
                    ? tr("sound_device.fallback_none")
                    : tr("sound_device.fallback_set", SoundDevicePlayer.shortLabel(fbId)));
            fallbackSlotBtn.setSelected(pickTarget == 4 || !fbId.isEmpty());
            fallbackSlotBtn.lock(!ready, tr("device.sync_wait"));
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (channelBox != null && !Desk.hit(mouseX, mouseY, channelBox.getX() - 4, channelBox.getY() - 3,
                channelBox.getWidth() + 8, 17)) {
            finishChannelEdit(true);
            if (getFocused() == channelBox) setFocused(null);
        }
        // Right-click on Night / Alert / Events / Fallback slot buttons clears them quickly
        if (button == 1) {
            CrowdData.Emitter e = emitter();
            if (e != null) {
                if (nightSlotBtn != null && nightSlotBtn.isMouseOver(mouseX, mouseY) && !SoundDeviceData.nightSoundId(e).isEmpty()) {
                    e.soundNightId = "";
                    saveAndSyncChannel(e, false);
                    ToolSounds.deleted();
                    return true;
                }
                if (alertSlotBtn != null && alertSlotBtn.isMouseOver(mouseX, mouseY) && !SoundDeviceData.alertSoundId(e).isEmpty()) {
                    e.soundAlertId = "";
                    saveAndSyncChannel(e, false);
                    ToolSounds.deleted();
                    return true;
                }
                if (eventsSlotBtn != null && eventsSlotBtn.isMouseOver(mouseX, mouseY) && !SoundDeviceData.eventSounds(e).isEmpty()) {
                    e.soundEvents = null;
                    saveAndSyncChannel(e, false);
                    ToolSounds.deleted();
                    return true;
                }
                if (fallbackSlotBtn != null && fallbackSlotBtn.isMouseOver(mouseX, mouseY) && !SoundDeviceData.fallbackSoundId(e).isEmpty()) {
                    e.soundFallbackId = "";
                    saveAndSyncChannel(e, false);
                    ToolSounds.deleted();
                    return true;
                }
            }
        }
        if (button == 0 && searchBox != null
                && Desk.hit(mouseX, mouseY, searchBox.getX() - 4, searchBox.getY() - 3,
                searchBox.getWidth() + 8, 17)) {
            return super.mouseClicked(Compat1201.clamp(mouseX, searchBox.getX(), searchBox.getX() + searchBox.getWidth() - 1),
                    searchBox.getY() + 4, button);
        }
        if (button == 0 && channelBox != null
                && Desk.hit(mouseX, mouseY, channelBox.getX() - 4, channelBox.getY() - 3,
                channelBox.getWidth() + 8, 17)) {
            return super.mouseClicked(Compat1201.clamp(mouseX, channelBox.getX(), channelBox.getX() + channelBox.getWidth() - 1),
                    channelBox.getY() + 4, button);
        }
        if (button == 0 && Desk.hit(mouseX, mouseY, listRect.x(), listRect.y(), Math.max(0, listRect.w() - 5), listRect.h())) {
            int relY = (int) mouseY - (listRect.y() + 2) + scrollOffset;
            if (relY >= 0) {
                int idx = relY / ROW_H;
                if (idx >= 0 && idx < filtered.size()) {
                    selectSound(filtered.get(idx));
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
        if (Desk.hit(mouseX, mouseY, listRect.x(), listRect.y(), listRect.w(), listRect.h())) {
            int maxScroll = Math.max(0, filtered.size() * ROW_H - Math.max(1, listRect.h() - 4));
            scrollOffset = Compat1201.clamp(scrollOffset - (int) Math.round(scrollY * ROW_H * 2), 0, maxScroll);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (searchBox != null && searchBox.isFocused()) {
            if (keyCode == 256 || keyCode == 257 || keyCode == 335) {
                searchBox.setFocused(false);
                setFocused(null);
                return true;
            }
            searchBox.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        if (channelBox != null && channelBox.isFocused()) {
            if (keyCode == 256 || keyCode == 257 || keyCode == 335) {
                finishChannelEdit(keyCode != 256);
                channelBox.setFocused(false);
                setFocused(null);
                return true;
            }
            channelBox.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_DELETE && !(getFocused() instanceof UiValue v && v.editing())) {
            CrowdData.Emitter e = emitter();
            if (e != null) {
                if (pickTarget == 3 && !SoundDeviceData.nightSoundId(e).isEmpty()) {
                    e.soundNightId = "";
                    saveAndSyncChannel(e, false);
                    ToolSounds.deleted();
                    return true;
                } else if (pickTarget == 4 && !SoundDeviceData.fallbackSoundId(e).isEmpty()) {
                    e.soundFallbackId = "";
                    saveAndSyncChannel(e, false);
                    ToolSounds.deleted();
                    return true;
                } else if (pickTarget == 1 && !SoundDeviceData.alertSoundId(e).isEmpty()) {
                    e.soundAlertId = "";
                    saveAndSyncChannel(e, false);
                    ToolSounds.deleted();
                    return true;
                } else if (pickTarget == 2 && !SoundDeviceData.eventSounds(e).isEmpty()) {
                    e.soundEvents = null;
                    saveAndSyncChannel(e, false);
                    ToolSounds.deleted();
                    return true;
                } else if (pickTarget == 0 && e.soundId != null && !e.soundId.isBlank()) {
                    SoundDevicePlayer.stopPreview();
                    e.soundId = "";
                    saveAndSyncChannel(e, false);
                    ToolSounds.deleted();
                    return true;
                }
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    protected void drawContent(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        syncControls();
        UiKit.sectionCard(gg, leftCard, -1);
        UiKit.sectionCard(gg, rightCard, -1);
        UiKit.rule(gg, footerRule.x(), footerRule.y(), footerRule.w());

        if (searchBox != null) {
            Desk.input(gg, searchBox, 16);
            if (!searchBox.isFocused() && searchBox.getValue().isEmpty()) {
                PanelSkin.glyph(gg, 67, searchBox.getX(), searchBox.getY() - 2, 12, 1);
                PanelSkin.text(gg, tr("sound_device.search"), searchBox.getX() + 15, searchBox.getY(), Desk.soft());
            }
        }

        // Sound list
        PanelSkin.fill(gg, listRect.x(), listRect.y(), listRect.w(), listRect.h(), Desk.well());
        PanelSkin.edge(gg, listRect.x(), listRect.y(), listRect.w(), listRect.h(), Desk.rim());
        String mainId = displayed == null ? "" : SoundDeviceData.sanitizeSoundId(displayed.soundId);
        String nightId = displayed == null ? "" : SoundDeviceData.nightSoundId(displayed);
        String alertId = displayed == null ? "" : SoundDeviceData.alertSoundId(displayed);
        String fallbackId = displayed == null ? "" : SoundDeviceData.fallbackSoundId(displayed);
        List<String> eventIds = displayed == null ? List.of() : SoundDeviceData.eventSounds(displayed);
        int activeAccent = switch (pickTarget) {
            case 1 -> ALERT_ACCENT;
            case 2 -> EVENT_ACCENT;
            case 3 -> NIGHT_ACCENT;
            case 4 -> FALLBACK_ACCENT;
            default -> ACCENT;
        };

        gg.enableScissor(listRect.x() + 1, listRect.y() + 1, listRect.right() - 1, listRect.bottom() - 1);
        try {
            if (filtered.isEmpty()) {
                String emptyMsg = filterMode == 2 ? tr("sound_device.empty_custom")
                        : (filterMode == 1 ? tr("sound_device.empty_builtin") : tr("sound_device.empty_list"));
                PanelSkin.textCenter(gg, Desk.cut(emptyMsg, listRect.w() - 12),
                        listRect.x() + listRect.w() / 2, listRect.y() + listRect.h() / 2 - 4, Desk.soft());
            } else {
                int y0 = listRect.y() + 2 - scrollOffset;
                int rowW = listRect.w() - 8;
                int builtinTagCol = UiStyle.orbit() ? 0x9A661C : 0xE2AE5A;
                int customTagCol = UiStyle.orbit() ? 0x16786E : ACCENT;
                int end = Math.min(filtered.size(), (scrollOffset + listRect.h() + ROW_H - 1) / ROW_H);
                for (int i = scrollOffset / ROW_H; i < end; i++) {
                    int ry = y0 + i * ROW_H;
                    if (ry + ROW_H < listRect.y() || ry > listRect.bottom()) continue;
                    SoundDevicePlayer.SoundEntry entry = filtered.get(i);
                    boolean sel = switch (pickTarget) {
                        case 1 -> entry.id().equals(alertId);
                        case 2 -> eventIds.contains(entry.id());
                        case 3 -> entry.id().equals(nightId);
                        case 4 -> entry.id().equals(fallbackId);
                        default -> entry.id().equals(mainId);
                    };
                    boolean hov = Desk.hit(mouseX, mouseY, listRect.x() + 2, ry, rowW, ROW_H - 1);
                    if (sel || hov) {
                        int fillCol = sel ? UiTheme.mix(Desk.bed(), activeAccent, 0.25)
                                : UiTheme.mix(Desk.bed(), activeAccent, 0.12);
                        PanelSkin.fill(gg, listRect.x() + 2, ry, rowW, ROW_H - 1, fillCol);
                        if (sel) {
                            PanelSkin.fill(gg, listRect.x() + 2, ry, 2, ROW_H - 1, activeAccent);
                        }
                    }
                    String tag = entry.builtin() ? tr("sound_device.tag_builtin")
                            : (entry.custom() ? tr("sound_device.tag_custom") : tr("sound_device.tag_vanilla"));
                    int tagColor = entry.builtin() ? builtinTagCol
                            : (entry.custom() ? customTagCol : Desk.soft());
                    int tagW = Desk.fw(tag) + 4;
                    PanelSkin.text(gg, tag, listRect.x() + 6, ry + 4, tagColor);
                    String labelText = (pickTarget == 2 && sel ? "+ " : "") + entry.displayName();
                    PanelSkin.text(gg, Desk.cut(labelText, Math.max(24, rowW - tagW - 10)),
                            listRect.x() + 6 + tagW + 2, ry + 4, sel ? Desk.ink() : UiTheme.text);
                }
            }
        } finally {
            gg.disableScissor();
        }
        Desk.scroll(gg, listRect.right() - 4, listRect.y() + 2, listRect.h() - 4,
                Math.max(1, filtered.size() * ROW_H), scrollOffset);

        long now = Util.getMillis();
        if (lastDiag == null || now >= nextDiagAt) {
            lastDiag = SoundDevicePlayer.diagnose(displayed);
            nextDiagAt = now + 100L;
        }
        SoundDevicePlayer.LiveDiag diag = lastDiag;

        // Right column row labels
        if (rightTab == 0) {
            UiKit.labeledRow(gg, font, rightRows[2], valueWidth, 4, UiIcons.STAT_AREA, tr("common.radius"), ACCENT, UiTheme.muted);
            UiKit.labeledRow(gg, font, rightRows[3], valueWidth, 4, UiIcons.WORLD_POWER, tr("sound_device.volume"), ACCENT, UiTheme.muted);
        } else if (rightTab == 1) {
            UiKit.labeledRow(gg, font, rightRows[5], valueWidth, 4, UiIcons.STAT_AREA, tr("sound_device.interval"), EVENT_ACCENT, UiTheme.muted);
        } else {
            UiKit.labeledRow(gg, font, rightRows[1], valueWidth, 4, UiIcons.WORLD_POWER, tr("sound_device.pitch"), ACCENT, UiTheme.muted);
            if (channelBox != null) {
                UiKit.text(gg, tr("sound_device.channel"), rightRows[4].x() + 2,
                        rightRows[4].y() + (rightRows[4].h() - UiKit.FONT_H) / 2, UiTheme.muted);
                Desk.input(gg, channelBox, 16);
                if (!channelBox.isFocused() && channelBox.getValue().isEmpty()) {
                    PanelSkin.text(gg, tr("sound_device.channel_hint"), channelBox.getX() + 4, channelBox.getY(), Desk.soft());
                }
            }
            // Row 5: compact live acoustic telemetry summary
            if (rightRows.length > 5 && displayed != null) {
                String roomLabel = tr("sound_device.room_" + diag.roomKey());
                String summary = tr("sound_device.adv_diag",
                        roomLabel, diag.reverbPct(), diag.channelPeers(), diag.nearbyActors());
                int sy = rightRows[5].y() + (rightRows[5].h() - UiKit.FONT_H) / 2;
                UiKit.text(gg, UiKit.ellipsis(font, summary, rightRows[5].w() - 4),
                        rightRows[5].x() + 2, sy, Desk.soft());
            }
        }

        // Live Acoustic Diagnostic Footer Bar
        int fy = footerRect.y() + (footerRect.h() - UiKit.FONT_H) / 2;
        int rightReserve = 0;
        if (displayed != null) {
            if (!diag.muteReasonKey().isEmpty()) {
                String badge = tr("sound_device.mute_" + diag.muteReasonKey());
                int badgeCol = UiStyle.orbit() ? 0x9F431B : 0xE8A962;
                rightReserve = UiKit.badge(gg, font, footerRect.right(), footerRect.y() + 1, badge, badgeCol) + UiMetrics.GAP;
            } else if (Boolean.TRUE.equals(displayed.redstoneControlled)) {
                int p = Compat1201.clamp(displayed.redstonePower, 0, 15);
                int pct = (int) Math.round((p / 15.0) * 100.0);
                String badge = tr("sound_device.signal_vol", p, pct);
                int badgeCol = UiStyle.orbit() ? (p > 0 ? 0x12695f : 0x9f431b) : (p > 0 ? 0x45D6C8 : 0xe8a962);
                rightReserve = UiKit.badge(gg, font, footerRect.right(), footerRect.y() + 1, badge, badgeCol) + UiMetrics.GAP;
            } else if (diag.usingFallback()) {
                String badge = tr("sound_device.using_fallback");
                int badgeCol = UiStyle.orbit() ? 0x1B6D42 : FALLBACK_ACCENT;
                rightReserve = UiKit.badge(gg, font, footerRect.right(), footerRect.y() + 1, badge, badgeCol) + UiMetrics.GAP;
            }
        }

        String leftStatus;
        if (displayed == null) {
            leftStatus = tr("device.sync_wait");
        } else {
            StringBuilder sb = new StringBuilder();
            sb.append(tr("sound_device.diag_gain", diag.gainPct()));
            if (diag.occlusionPct() > 2) {
                sb.append(" · ").append(tr("sound_device.diag_occ", diag.occlusionPct()));
            }
            if (diag.reverbPct() > 2) {
                sb.append(" · ").append(tr("sound_device.room_" + diag.roomKey()));
            }
            if (!diag.boundZoneId().isEmpty()) {
                sb.append(" · ").append(tr("sound_device.diag_zone", diag.boundZoneId()));
            } else if (SoundDeviceData.crowdLinked(displayed)) {
                sb.append(" · ").append(tr("sound_device.diag_crowd", diag.nearbyActors()));
            }
            if (diag.channelPeers() > 1) {
                sb.append(" · ").append(tr("sound_device.diag_peers", diag.channelPeers()));
            }
            leftStatus = sb.toString();
        }
        UiKit.text(gg, UiKit.ellipsis(font, leftStatus, Math.max(0, footerRect.w() - rightReserve)),
                footerRect.x(), fy, UiTheme.muted);
    }
}
