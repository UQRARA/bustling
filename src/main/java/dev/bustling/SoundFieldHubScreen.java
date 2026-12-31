package dev.bustling;

import static dev.bustling.Texts.tr;

import java.util.List;
import net.minecraft.Util;
import net.minecraft.network.chat.Component;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

/**
 * Dedicated Sound Field Management Console accessible directly from Client Settings (WorldScreen).
 * Organizes Sound Field Devices into shared spatial channels (A..H -> A1, A2, B1, B2...),
 * surfaces full acoustic telemetry, and applies presets & shared settings to an entire channel in one click.
 */
public final class SoundFieldHubScreen extends UiScreen {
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

    private final Screen parent;
    private String selectedChannel;
    private String selectedNodeId = "";
    private int presetIndex = 0;
    private int scrollOffset = 0;
    private int auditionMode = 0; // 0 = day/main, 1 = night, 2 = alert
    private long lastRowClickMs = 0L;
    private String lastRowClickId = "";

    // Top channel strip (A..H + Equip Handheld Channel button)
    private final UiButton[] channelBtns = new UiButton[SoundDeviceData.STANDARD_CHANNELS.length];
    private UiButton equipChannelBtn;

    // Left column node action buttons
    private UiButton locateBtn, editNodeBtn;

    // Right column channel-wide console controls
    private UiButton presetPrevBtn, presetNameBtn, presetApplyBtn;
    private UiButton spaceEnvBtn, space3dBtn, spaceZoneBtn;
    private UiValue volumeVal, radiusVal;
    private UiButton occBtn, revBtn, crowdBtn;
    private UiButton schedBtn, auditionBtn, detailBtn;

    private UiRect leftCard = UiRect.EMPTY;
    private UiRect rightCard = UiRect.EMPTY;
    private UiRect detailBox = UiRect.EMPTY;
    private UiRect nodeListRect = UiRect.EMPTY;
    private UiRect footerRule = UiRect.EMPTY;
    private UiRect footerRect = UiRect.EMPTY;
    private UiRect[] rightRows = new UiRect[0];
    private int valueWidth = 58;
    private List<CrowdData.Emitter> cachedMembers = List.of();
    private CrowdData.Emitter displayedTemplate;
    private final int[] channelCounts = new int[SoundDeviceData.STANDARD_CHANNELS.length];
    private SoundDevicePlayer.ChannelDiag channelDiag;
    private SoundDevicePlayer.GlobalDiag globalDiag;
    private long refreshAt, cachedRevision;
    private int cachedSize;
    private String cachedDimension;
    private CrowdData.Emitter selectedMember;

    private SoundFieldHubScreen(Screen parent, String initialChannel) {
        super(tr("sound_hub.title"));
        this.parent = parent;
        String ch = SoundDeviceData.sanitizeChannel(initialChannel);
        this.selectedChannel = SoundDeviceData.isStandardChannel(ch) ? ch : SoundDeviceClient.activeChannel();
        if (!SoundDeviceData.isStandardChannel(this.selectedChannel)) {
            this.selectedChannel = "A";
        }
    }

    public static void open(Screen parent) {
        open(parent, SoundDeviceClient.activeChannel());
    }

    public static void open(Screen parent, String channel) {
        Minecraft.getInstance().setScreen(new SoundFieldHubScreen(parent, channel));
    }

    void returnFromDetail(String channel, String nodeId) {
        if (SoundDeviceData.isStandardChannel(channel)) {
            if (!channel.equals(selectedChannel)) scrollOffset = 0;
            selectedChannel = channel;
            selectedNodeId = nodeId;
        }
        Minecraft.getInstance().setScreen(this);
    }

    @Override protected Screen parentScreen() { return parent; }
    @Override protected int nominalWidth() { return 408; }
    @Override protected int nominalHeight() { return 254; }
    @Override protected int accentColor() { return SoundDeviceData.channelColor(selectedChannel); }
    @Override protected String backgroundMode() { return "diffuser"; }
    @Override protected int titleIcon() { return 79; }
    @Override protected boolean canReset() { return false; }

    @Override
    public void removed() {
        SoundDevicePlayer.stopPreview();
        super.removed();
    }

    private String currentDim() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null ? mc.level.dimension().location().toString() : null;
    }

    private void refreshMembers() {
        long now = Util.getMillis();
        long revision = WorldSystem.allocationRevision();
        String dim = currentDim();
        if (now < refreshAt && cachedRevision == revision && cachedSize == CrowdData.EMITTERS.size()
                && java.util.Objects.equals(dim, cachedDimension)) return;
        cachedDimension = dim;
        cachedRevision = revision;
        cachedSize = CrowdData.EMITTERS.size();
        refreshAt = now + 100L;
        cachedMembers = SoundDeviceData.channelMembers(CrowdData.EMITTERS, dim, selectedChannel, channelCounts);
        int maxScroll = Math.max(0, cachedMembers.size() * ROW_H - Math.max(1, nodeListRect.h() - 4));
        scrollOffset = Compat1201.clamp(scrollOffset, 0, maxScroll);
        selectedMember = null;
        for (CrowdData.Emitter e : cachedMembers) {
            if (e.id.equals(selectedNodeId)) { selectedMember = e; break; }
        }
        if (selectedMember == null) {
            if (!selectedNodeId.isEmpty()) SoundDevicePlayer.stopPreview();
            if (!cachedMembers.isEmpty()) selectedMember = Compat1201.first(cachedMembers);
            selectedNodeId = selectedMember == null ? "" : selectedMember.id;
            scrollOffset = 0;
        }
        channelDiag = SoundDevicePlayer.diagnoseChannel(selectedChannel, cachedMembers);
        globalDiag = SoundDevicePlayer.diagnoseGlobal();
    }

    private CrowdData.Emitter selectedNode() {
        refreshMembers();
        return selectedMember;
    }

    private CrowdData.Emitter channelPrimary() {
        return selectedNode();
    }

    @Override
    protected void buildWidgets() {
        refreshAt = 0L;
        lastRowClickId = "";
        UiRect area = bodyRect;
        footerRect = area.bottomSlice(13);
        area = area.trimBottom(13, UiMetrics.GAP_TIGHT);
        footerRule = area.bottomSlice(2);
        area = area.trimBottom(2, UiMetrics.GAP_TIGHT);

        // Top strip: [A] [B] [C] [D] [E] [F] [G] [H]  |  [手持: A]
        UiRect topStrip = area.topSlice(UiMetrics.TAB_H);
        area = area.trimTop(UiMetrics.TAB_H, UiMetrics.GAP_TIGHT);
        int equipW = 68;
        UiRect chStrip = topStrip.trimRight(equipW, UiMetrics.GAP_TIGHT);
        UiRect[] chCols = chStrip.columns(SoundDeviceData.STANDARD_CHANNELS.length, 2);
        for (int i = 0; i < SoundDeviceData.STANDARD_CHANNELS.length; i++) {
            final String ch = SoundDeviceData.STANDARD_CHANNELS[i];
            int col = SoundDeviceData.channelColor(ch);
            channelBtns[i] = addRenderableWidget(new UiButton(chCols[i].x(), chCols[i].y(), chCols[i].w(), chCols[i].h(),
                    ch, -1, UiButton.Style.TAB, () -> selectChannel(ch))
                    .accent(col).tip(tr("sound_hub.channel_tab_tip", ch)));
        }
        equipChannelBtn = addRenderableWidget(new UiButton(topStrip.right() - equipW, topStrip.y(), equipW, topStrip.h(),
                tr("sound_hub.equip_ch", selectedChannel), -1, UiButton.Style.BUTTON, this::equipSelectedChannel)
                .accent(accentColor()).tip(tr("sound_hub.equip_ch_tip")));

        int available = area.w() - UiMetrics.GAP;
        int leftW = (int) Math.round(available * (available < 340 ? 0.505 : 0.525));
        leftCard = new UiRect(area.x(), area.y(), leftW, area.h());
        rightCard = new UiRect(area.x() + leftW + UiMetrics.GAP, area.y(),
                available - leftW, area.h());

        // Left column: Top detail info box + scrollable node list (A1, A2, A3...) + [定位] [编辑单灯]
        UiRect leftInner = leftCard.inset(UiMetrics.PAD_COMPACT);
        int detailH = 56;
        detailBox = leftInner.topSlice(detailH);
        UiRect restLeft = leftInner.trimTop(detailH, UiMetrics.GAP_TIGHT);
        UiRect bottomBtns = restLeft.bottomSlice(UiMetrics.ROW_H_COMPACT);
        UiRect[] bCols = bottomBtns.columns(2, UiMetrics.GAP_TIGHT);
        locateBtn = addRenderableWidget(new UiButton(bCols[0].x(), bCols[0].y(), bCols[0].w(), bCols[0].h(),
                tr("sound_hub.locate"), -1, UiButton.Style.BUTTON, this::locateSelectedNode)
                .accent(accentColor()).tip(tr("sound_hub.locate_tip")));
        editNodeBtn = addRenderableWidget(new UiButton(bCols[1].x(), bCols[1].y(), bCols[1].w(), bCols[1].h(),
                tr("sound_hub.edit_node"), -1, UiButton.Style.BUTTON, this::openSelectedNodeDetail)
                .accent(accentColor()).tip(tr("sound_hub.edit_node_tip")));
        nodeListRect = restLeft.trimBottom(UiMetrics.ROW_H_COMPACT, UiMetrics.GAP_TIGHT);

        // Right column: 6 airy channel-wide control rows (edits sync ALL nodes in selectedChannel!)
        UiRect rightInner = rightCard.inset(UiMetrics.PAD_COMPACT);
        rightRows = rightInner.rows(6, UiMetrics.GAP_TIGHT);
        valueWidth = Compat1201.clamp(rightInner.w() - 62, 52, 70);

        // Row 0: [<] [Scene Preset] [套用]
        int rH0 = Math.min(UiMetrics.ROW_H, Math.max(14, rightRows[0].h()));
        int rY0 = rightRows[0].y() + (rightRows[0].h() - rH0) / 2;
        int navW = 16;
        int applyW = 36;
        int midW = Math.max(48, rightRows[0].w() - navW - applyW - UiMetrics.GAP_TIGHT * 2);
        presetPrevBtn = addRenderableWidget(new UiButton(rightRows[0].x(), rY0, navW, rH0,
                "<", -1, UiButton.Style.BUTTON, () -> stepPreset(-1))
                .accent(accentColor()).tip(tr("sound_device.preset_cycle_tip")));
        presetNameBtn = addRenderableWidget(new UiButton(rightRows[0].x() + navW + UiMetrics.GAP_TIGHT, rY0, midW, rH0,
                "", -1, UiButton.Style.BUTTON, () -> stepPreset(1))
                .accent(accentColor()).tip(tr("sound_device.preset_cycle_tip")));
        presetApplyBtn = addRenderableWidget(new UiButton(rightRows[0].right() - applyW, rY0, applyW, rH0,
                tr("sound_device.preset_apply"), -1, UiButton.Style.BUTTON, this::applyPresetToChannel)
                .accent(accentColor()).tip(tr("sound_hub.preset_apply_channel_tip")));

        // Row 1: [包络] [3D] [区域]
        UiRect[] spCols = rightRows[1].columns(3, UiMetrics.GAP_TIGHT);
        int sH = Math.min(UiMetrics.ROW_H, Math.max(14, rightRows[1].h()));
        int sY = rightRows[1].y() + (rightRows[1].h() - sH) / 2;
        spaceEnvBtn = addRenderableWidget(new UiButton(spCols[0].x(), sY, spCols[0].w(), sH,
                tr("sound_device.space_envelope"), -1, UiButton.Style.TAB, () -> setChannelSpace(SoundDeviceData.SPACE_ENVELOPE))
                .accent(accentColor()).tip(tr("sound_device.space_envelope_tip")));
        space3dBtn = addRenderableWidget(new UiButton(spCols[1].x(), sY, spCols[1].w(), sH,
                tr("sound_device.space_point3d"), -1, UiButton.Style.TAB, () -> setChannelSpace(SoundDeviceData.SPACE_POINT3D))
                .accent(accentColor()).tip(tr("sound_device.space_point3d_tip")));
        spaceZoneBtn = addRenderableWidget(new UiButton(spCols[2].x(), sY, spCols[2].w(), sH,
                tr("sound_device.space_zone"), -1, UiButton.Style.TAB, () -> setChannelSpace(SoundDeviceData.SPACE_ZONE))
                .accent(accentColor()).tip(tr("sound_device.space_zone_tip")));

        // Row 2: Channel Volume %
        volumeVal = addValue(rightRows[2], 0.0, 100.0, 5.0, 0,
                () -> {
                    CrowdData.Emitter p = channelPrimary();
                    return p == null ? 100.0 : Math.round(SoundDeviceData.baseVolume(p) * 100.0);
                },
                v -> {
                    CrowdData.Emitter p = channelPrimary();
                    if (p == null || displayedTemplate != p) return;
                    p.soundVolume = Compat1201.clamp(v / 100.0, 0.0, 1.0);
                    commitChannelEdit(p, false);
                }, tr("sound_hub.volume_tip"));

        // Row 3: Channel Radius (syncs whole channel cleanly)
        radiusVal = addValue(rightRows[3], SoundDeviceData.MIN_RADIUS, SoundDeviceData.MAX_RADIUS, 2.0, 0,
                () -> {
                    CrowdData.Emitter p = channelPrimary();
                    return p == null ? SoundDeviceData.RESET_RADIUS : SoundDeviceData.radius(p);
                },
                v -> {
                    CrowdData.Emitter p = channelPrimary();
                    if (p == null || displayedTemplate != p) return;
                    p.soundRadius = v;
                    commitChannelEdit(p, true);
                }, tr("sound_hub.radius_tip"));

        // Row 4: [闷音] [混响] [人流]
        UiRect[] togCols = rightRows[4].columns(3, UiMetrics.GAP_TIGHT);
        int tH = Math.min(UiMetrics.ROW_H, Math.max(14, rightRows[4].h()));
        int tY = rightRows[4].y() + (rightRows[4].h() - tH) / 2;
        occBtn = addRenderableWidget(new UiButton(togCols[0].x(), tY, togCols[0].w(), tH,
                tr("sound_hub.occ_short"), -1, UiButton.Style.TAB, this::toggleChannelOcclusion)
                .accent(accentColor()).tip(tr("sound_device.occlusion_tip")));
        revBtn = addRenderableWidget(new UiButton(togCols[1].x(), tY, togCols[1].w(), tH,
                tr("sound_hub.rev_short"), -1, UiButton.Style.TAB, this::toggleChannelReverb)
                .accent(accentColor()).tip(tr("sound_device.reverb_tip")));
        crowdBtn = addRenderableWidget(new UiButton(togCols[2].x(), tY, togCols[2].w(), tH,
                tr("sound_hub.crowd_short"), -1, UiButton.Style.TAB, this::toggleChannelCrowdLink)
                .accent(accentColor()).tip(tr("sound_device.crowd_link_tip")));

        // Row 5: [时段] [试听] [曲库]
        UiRect[] actCols = rightRows[5].columns(3, UiMetrics.GAP_TIGHT);
        int aH = Math.min(UiMetrics.ROW_H, Math.max(14, rightRows[5].h()));
        int aY = rightRows[5].y() + (rightRows[5].h() - aH) / 2;
        schedBtn = addRenderableWidget(new UiButton(actCols[0].x(), aY, actCols[0].w(), aH,
                tr("sound_hub.sched_short"), -1, UiButton.Style.BUTTON, this::cycleChannelSchedule)
                .accent(accentColor()).tip(tr("sound_device.schedule_tip")));
        auditionBtn = addRenderableWidget(new UiButton(actCols[1].x(), aY, actCols[1].w(), aH,
                tr("sound_hub.audition_day"), -1, UiButton.Style.BUTTON, this::toggleChannelAudition)
                .accent(accentColor()).tip(tr("sound_hub.audition_tip")));
        detailBtn = addRenderableWidget(new UiButton(actCols[2].x(), aY, actCols[2].w(), aH,
                tr("sound_hub.tracks"), -1, UiButton.Style.BUTTON, this::openSelectedNodeDetail)
                .accent(accentColor()).tip(tr("sound_hub.tracks_tip")));

        syncControls();
    }

    private UiValue addValue(UiRect row, double min, double max, double step, int decimals,
                             java.util.function.DoubleSupplier get, java.util.function.DoubleConsumer set, String tip) {
        int h = Math.min(UiMetrics.ROW_H, Math.max(13, row.h()));
        int y = row.y() + (row.h() - h) / 2;
        UiValue val = new UiValue(row.right() - valueWidth, y, valueWidth, h, min, max, step, get, set, decimals, valueWidth < 58)
                .tip(tip);
        return addRenderableWidget(val);
    }

    private void selectChannel(String ch) {
        if (ch.equals(selectedChannel)) return;
        selectedChannel = ch;
        scrollOffset = 0;
        SoundDevicePlayer.stopPreview();
        ToolSounds.step(true);
        refreshAt = 0L;
        auditionMode = 0;
        lastRowClickId = "";
        syncControls();
    }

    private void equipSelectedChannel() {
        SoundDeviceClient.setActiveChannel(selectedChannel);
        ToolSounds.pasted();
        int nextIdx = SoundDeviceData.nextFreeNodeIndex(CrowdData.EMITTERS, currentDim(), selectedChannel, null);
        ToolHud.notify(tr("sound_device.channel_switched", selectedChannel, selectedChannel + (nextIdx > 0 ? Integer.toString(nextIdx) : "…")));
    }

    private void locateSelectedNode() {
        CrowdData.Emitter node = selectedNode();
        if (node == null) return;
        SoundDevicePlayer.stopPreview();
        SoundDeviceClient.highlightNode(node.id);
        ToolSounds.step(true);
        ToolHud.notify(tr("sound_hub.located_notice", SoundDeviceData.nodeLabel(node),
                (int) Math.floor(node.a[0]), (int) Math.floor(node.a[1] - 0.5), (int) Math.floor(node.a[2])));
        if (minecraft != null) {
            minecraft.setScreen(null);
        }
    }

    private void openSelectedNodeDetail() {
        CrowdData.Emitter node = selectedNode();
        if (node == null) return;
        SoundDevicePlayer.stopPreview();
        SoundDeviceScreen.open(node.id, this);
    }

    private void stepPreset(int delta) {
        int n = SoundDeviceData.PRESETS.size();
        if (n <= 0) return;
        presetIndex = Math.floorMod(presetIndex + delta, n);
        ToolSounds.step(true);
    }

    private void commitChannelEdit(CrowdData.Emitter primary, boolean syncRadius) {
        if (primary == null) return;
        SoundDeviceData.refresh(primary);
        SoundDeviceData.syncChannelPeers(CrowdData.EMITTERS, primary, syncRadius);
        refreshAt = 0L;
        CrowdData.save();
    }

    private void applyPresetToChannel() {
        CrowdData.Emitter primary = channelPrimary();
        if (primary == null || SoundDeviceData.PRESETS.isEmpty()) return;
        SoundDeviceData.ScenePreset preset = SoundDeviceData.PRESETS.get(Math.floorMod(presetIndex, SoundDeviceData.PRESETS.size()));
        SoundDevicePlayer.stopPreview();
        String keepChannel = SoundDeviceData.channel(primary);
        SoundDeviceData.applyPreset(primary, preset.id());
        // Preserve the channel slot (A/B/C...) instead of replacing it with preset default channel!
        if (!keepChannel.isEmpty()) {
            primary.soundChannel = keepChannel;
        }
        commitChannelEdit(primary, true);
        ToolSounds.pasted();
    }

    private void setChannelSpace(String space) {
        CrowdData.Emitter primary = channelPrimary();
        if (primary == null) return;
        primary.soundSpace = space;
        commitChannelEdit(primary, false);
        ToolSounds.step(true);
    }

    private void toggleChannelOcclusion() {
        CrowdData.Emitter primary = channelPrimary();
        if (primary == null) return;
        primary.soundOcclusion = !SoundDeviceData.occlusionEnabled(primary);
        commitChannelEdit(primary, false);
        ToolSounds.step(Boolean.TRUE.equals(primary.soundOcclusion));
    }

    private void toggleChannelReverb() {
        CrowdData.Emitter primary = channelPrimary();
        if (primary == null) return;
        primary.soundReverb = !SoundDeviceData.reverbEnabled(primary);
        commitChannelEdit(primary, false);
        ToolSounds.step(Boolean.TRUE.equals(primary.soundReverb));
    }

    private void toggleChannelCrowdLink() {
        CrowdData.Emitter primary = channelPrimary();
        if (primary == null) return;
        primary.soundCrowdLink = !SoundDeviceData.crowdLinked(primary);
        commitChannelEdit(primary, false);
        ToolSounds.step(Boolean.TRUE.equals(primary.soundCrowdLink));
    }

    private void cycleChannelSchedule() {
        CrowdData.Emitter primary = channelPrimary();
        if (primary == null) return;
        String cur = SoundDeviceData.schedule(primary);
        int idx = 0;
        for (int i = 0; i < SCHEDULES.length; i++) {
            if (SCHEDULES[i].equals(cur)) { idx = i; break; }
        }
        primary.soundSchedule = SCHEDULES[(idx + 1) % SCHEDULES.length];
        commitChannelEdit(primary, false);
        ToolSounds.step(true);
    }

    private static String auditionTrack(CrowdData.Emitter node, int mode) {
        if (node == null) return "";
        return switch (mode) {
            case 1 -> SoundDeviceData.nightSoundId(node);
            case 2 -> SoundDeviceData.alertSoundId(node);
            default -> SoundDeviceData.sanitizeSoundId(node.soundId);
        };
    }

    private int availableMode(CrowdData.Emitter node, int start) {
        for (int i = 0; i < 3; i++) {
            int mode = (start + i) % 3;
            if (!auditionTrack(node, mode).isEmpty()) return mode;
        }
        return -1;
    }

    private void toggleChannelAudition() {
        CrowdData.Emitter primary = channelPrimary();
        if (primary == null) return;
        if (SoundDevicePlayer.isPreviewing()) {
            SoundDevicePlayer.stopPreview();
            return;
        }
        String fb = SoundDeviceData.fallbackSoundId(primary);
        String target = auditionTrack(primary, auditionMode);
        if (target.isEmpty()) return;
        String playable = SoundDevicePlayer.resolvePlayableSound(target, fb, null);
        if (!playable.isEmpty()) {
            SoundDevicePlayer.startPreview(playable, (float) SoundDeviceData.baseVolume(primary),
                    true, SoundDeviceData.effectivePitch(primary));
        }
    }

    private void syncControls() {
        CrowdData.Emitter primary = channelPrimary();
        if (displayedTemplate != primary) {
            cancelFocusedValue();
            displayedTemplate = primary;
        }
        int col = accentColor();
        for (int i = 0; i < SoundDeviceData.STANDARD_CHANNELS.length; i++) {
            String ch = SoundDeviceData.STANDARD_CHANNELS[i];
            int count = channelCounts[i];
            channelBtns[i].setLabel(count > 0 ? (ch + "·" + count) : ch);
            channelBtns[i].setSelected(ch.equals(selectedChannel));
        }
        boolean isEquipped = selectedChannel.equalsIgnoreCase(SoundDeviceClient.activeChannel());
        equipChannelBtn.accent(col);
        equipChannelBtn.setSelected(isEquipped);
        equipChannelBtn.setLabel(isEquipped
                ? tr("sound_hub.equipped_ch", selectedChannel)
                : tr("sound_hub.equip_ch", selectedChannel));

        boolean hasNodes = primary != null;
        String lockMsg = tr("sound_hub.empty_lock", selectedChannel);

        locateBtn.accent(col).lock(!hasNodes, lockMsg);
        editNodeBtn.accent(col).lock(!hasNodes, lockMsg);

        SoundDeviceData.ScenePreset curPreset = SoundDeviceData.PRESETS.get(Math.floorMod(presetIndex, SoundDeviceData.PRESETS.size()));
        presetPrevBtn.accent(col).lock(!hasNodes, lockMsg);
        presetNameBtn.accent(col).setLabel(tr("sound_device.preset_" + curPreset.id()));
        presetNameBtn.lock(!hasNodes, lockMsg);
        presetApplyBtn.accent(col).lock(!hasNodes, lockMsg);

        String sp = hasNodes ? SoundDeviceData.spaceMode(primary) : SoundDeviceData.SPACE_ENVELOPE;
        spaceEnvBtn.accent(col).setSelected(hasNodes && SoundDeviceData.SPACE_ENVELOPE.equals(sp));
        space3dBtn.accent(col).setSelected(hasNodes && SoundDeviceData.SPACE_POINT3D.equals(sp));
        spaceZoneBtn.accent(col).setSelected(hasNodes && SoundDeviceData.SPACE_ZONE.equals(sp));
        spaceEnvBtn.lock(!hasNodes, lockMsg);
        space3dBtn.lock(!hasNodes, lockMsg);
        spaceZoneBtn.lock(!hasNodes, lockMsg);

        volumeVal.lock(!hasNodes, lockMsg);
        radiusVal.lock(!hasNodes, lockMsg);

        occBtn.accent(col).setSelected(hasNodes && SoundDeviceData.occlusionEnabled(primary));
        occBtn.lock(!hasNodes, lockMsg);
        revBtn.accent(col).setSelected(hasNodes && SoundDeviceData.reverbEnabled(primary));
        revBtn.lock(!hasNodes, lockMsg);
        crowdBtn.accent(col).setSelected(hasNodes && SoundDeviceData.crowdLinked(primary));
        crowdBtn.lock(!hasNodes, lockMsg);

        String sched = hasNodes ? SoundDeviceData.schedule(primary) : SoundDeviceData.SCHED_ALWAYS;
        schedBtn.accent(col).setLabel(tr("sound_hub.sched_" + sched));
        schedBtn.lock(!hasNodes, lockMsg);

        int mode = availableMode(primary, auditionMode);
        auditionMode = Math.max(0, mode);
        boolean previewing = SoundDevicePlayer.isPreviewing();
        String audKey = previewing ? "sound_hub.audition_stop"
                : (auditionMode == 1 ? "sound_hub.audition_night"
                : (auditionMode == 2 ? "sound_hub.audition_alert" : "sound_hub.audition_day"));
        auditionBtn.accent(col).setLabel(mode >= 0 ? tr(audKey) : tr("sound_device.preview"));
        auditionBtn.setSelected(previewing);
        boolean hasAud = mode >= 0;
        auditionBtn.lock(!hasAud, hasNodes ? tr("sound_device.pick_first") : lockMsg);

        detailBtn.accent(col).lock(!hasNodes, lockMsg);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // Right-click on audition button cycles Day -> Night -> Alert audition track!
        if (button == 1 && auditionBtn != null && auditionBtn.isMouseOver(mouseX, mouseY)) {
            int next = availableMode(channelPrimary(), auditionMode + 1);
            if (next < 0 || next == auditionMode) return true;
            SoundDevicePlayer.stopPreview();
            auditionMode = next;
            ToolSounds.step(true);
            return true;
        }
        if (button == 0 && Desk.hit(mouseX, mouseY, nodeListRect.x(), nodeListRect.y(),
                Math.max(0, nodeListRect.w() - 5), nodeListRect.h())) {
            int relY = (int) mouseY - (nodeListRect.y() + 2) + scrollOffset;
            if (relY >= 0) {
                int idx = relY / ROW_H;
                if (idx >= 0 && idx < cachedMembers.size()) {
                    CrowdData.Emitter clicked = cachedMembers.get(idx);
                    long now = Util.getMillis();
                    if (selectedMember != clicked) {
                        SoundDevicePlayer.stopPreview();
                        selectedMember = clicked;
                        auditionMode = 0;
                    }
                    if (clicked.id.equals(lastRowClickId) && now - lastRowClickMs < 400L) {
                        selectedNodeId = clicked.id;
                        openSelectedNodeDetail();
                        return true;
                    }
                    selectedNodeId = clicked.id;
                    lastRowClickId = clicked.id;
                    lastRowClickMs = now;
                    ToolSounds.step(true);
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
        if (Desk.hit(mouseX, mouseY, nodeListRect.x(), nodeListRect.y(), nodeListRect.w(), nodeListRect.h())) {
            int maxScroll = Math.max(0, cachedMembers.size() * ROW_H - Math.max(1, nodeListRect.h() - 4));
            scrollOffset = Compat1201.clamp(scrollOffset - (int) Math.round(scrollY * ROW_H * 2), 0, maxScroll);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollY);
    }

    private static String mountShort(String mount) {
        String m = SoundDeviceData.sanitizeMount(mount);
        if (m == null || SoundDeviceData.MOUNT_FLOOR.equals(m)) return tr("sound_hub.mount_floor");
        if (SoundDeviceData.MOUNT_CEILING.equals(m)) return tr("sound_hub.mount_ceiling");
        return tr("sound_hub.mount_wall");
    }

    private static String shortTrack(String label) {
        int split = label.indexOf(" · ");
        return split < 0 ? label : label.substring(split + 3);
    }

    private void infoRow(GuiGraphics gg, int mx, int my, int dx, int dy, int width, int color, String full, String compact) {
        String visible = Desk.fw(full) > width ? compact : full;
        PanelSkin.text(gg, Desk.cut(visible, width), dx, dy, color);
        if (Desk.fw(full) > width && Desk.hit(mx, my, dx, dy - 1, width, 11)) {
            setTooltipForNextRenderPass(font.split(Component.literal(full), Math.min(this.width - 24, 220)));
        }
    }

    @Override
    protected void drawContent(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        syncControls();
        int col = accentColor();
        UiKit.sectionCard(gg, leftCard, -1);
        UiKit.sectionCard(gg, rightCard, -1);
        UiKit.rule(gg, footerRule.x(), footerRule.y(), footerRule.w());

        // Left Top: Detailed Channel Acoustic Information Card
        PanelSkin.fill(gg, detailBox.x(), detailBox.y(), detailBox.w(), detailBox.h(), Desk.well());
        PanelSkin.edge(gg, detailBox.x(), detailBox.y(), detailBox.w(), detailBox.h(), Desk.rim());
        PanelSkin.fill(gg, detailBox.x() + 1, detailBox.y() + 1, 2, detailBox.h() - 2, col);

        SoundDevicePlayer.ChannelDiag cdiag = channelDiag;
        CrowdData.Emitter primary = channelPrimary();
        int dx = detailBox.x() + 7;
        int dw = detailBox.w() - 11;
        if (primary == null) {
            PanelSkin.text(gg, Desk.cut(tr("sound_hub.channel_header_empty", selectedChannel), dw), dx, detailBox.y() + 7, Desk.ink());
            infoRow(gg, mouseX, mouseY, dx, detailBox.y() + 23, dw, Desk.soft(),
                    tr("sound_hub.empty_hint_1", selectedChannel, selectedChannel + "1", selectedChannel + "2"),
                    tr("sound_compact.empty_place", selectedChannel));
            infoRow(gg, mouseX, mouseY, dx, detailBox.y() + 36, dw, Desk.soft(), tr("sound_hub.empty_hint_2"),
                    tr("sound_compact.empty_sync", selectedChannel + "1", selectedChannel + "2"));
        } else {
            String header = tr("sound_hub.channel_header", selectedChannel, cdiag.nodeCount(), cdiag.gainPct());
            infoRow(gg, mouseX, mouseY, dx, detailBox.y() + 5, dw, Desk.ink(), header,
                    tr("sound_compact.summary", selectedChannel, cdiag.nodeCount(), cdiag.gainPct()));

            String mainLbl = SoundDevicePlayer.shortLabel(primary.soundId);
            String nightId = SoundDeviceData.nightSoundId(primary);
            String line1 = nightId.isEmpty()
                    ? tr("sound_hub.info_main", mainLbl)
                    : tr("sound_hub.info_day_night", mainLbl, SoundDevicePlayer.shortLabel(nightId));
            int trackWidth = Math.max(18, (dw - Desk.fw(tr("sound_compact.tracks", "", ""))) / 2);
            String tracks = nightId.isEmpty() ? tr("sound_hub.info_main", shortTrack(mainLbl))
                    : tr("sound_compact.tracks", Desk.cut(shortTrack(mainLbl), trackWidth),
                            Desk.cut(shortTrack(SoundDevicePlayer.shortLabel(nightId)), trackWidth));
            infoRow(gg, mouseX, mouseY, dx, detailBox.y() + 18, dw, UiTheme.text, line1, tracks);

            String alertId = SoundDeviceData.alertSoundId(primary);
            int evN = SoundDeviceData.eventSounds(primary).size();
            String line2 = tr("sound_hub.info_layers",
                    alertId.isEmpty() ? "-" : SoundDevicePlayer.shortLabel(alertId),
                    evN, SoundDeviceData.MAX_EVENT_SOUNDS,
                    SoundDeviceData.effectivePitch(primary));
            int alertWidth = Math.max(18, dw - Desk.fw(tr("sound_compact.layers", "", evN, SoundDeviceData.MAX_EVENT_SOUNDS)));
            String alert = alertId.isEmpty() ? "-" : Desk.cut(shortTrack(SoundDevicePlayer.shortLabel(alertId)), alertWidth);
            infoRow(gg, mouseX, mouseY, dx, detailBox.y() + 30, dw, Desk.soft(), line2,
                    tr("sound_compact.layers", alert, evN, SoundDeviceData.MAX_EVENT_SOUNDS));

            String roomLbl = tr("sound_device.room_" + cdiag.roomKey());
            String line3 = tr("sound_hub.info_live",
                    cdiag.occlusionPct(), roomLbl, cdiag.reverbPct(), cdiag.nearbyActors());
            infoRow(gg, mouseX, mouseY, dx, detailBox.y() + 42, dw, col, line3,
                    tr("sound_compact.live", cdiag.occlusionPct(), cdiag.reverbPct(), cdiag.nearbyActors()));
        }

        // Left Bottom: Channel Node List (A1, A2, A3...)
        PanelSkin.fill(gg, nodeListRect.x(), nodeListRect.y(), nodeListRect.w(), nodeListRect.h(), Desk.well());
        PanelSkin.edge(gg, nodeListRect.x(), nodeListRect.y(), nodeListRect.w(), nodeListRect.h(), Desk.rim());
        Minecraft mc = Minecraft.getInstance();
        double px = mc.player != null ? mc.player.getX() : 0.0;
        double py = mc.player != null ? mc.player.getY() : 0.0;
        double pz = mc.player != null ? mc.player.getZ() : 0.0;

        gg.enableScissor(nodeListRect.x() + 1, nodeListRect.y() + 1, nodeListRect.right() - 1, nodeListRect.bottom() - 1);
        try {
            if (cachedMembers.isEmpty()) {
                PanelSkin.textCenter(gg, Desk.cut(tr("sound_hub.no_nodes", selectedChannel), nodeListRect.w() - 8),
                        nodeListRect.x() + nodeListRect.w() / 2, nodeListRect.y() + nodeListRect.h() / 2 - 4, Desk.soft());
            } else {
                int y0 = nodeListRect.y() + 2 - scrollOffset;
                int rowW = nodeListRect.w() - 8;
                int end = Math.min(cachedMembers.size(), (scrollOffset + nodeListRect.h() + ROW_H - 1) / ROW_H);
                for (int i = scrollOffset / ROW_H; i < end; i++) {
                    int ry = y0 + i * ROW_H;
                    if (ry + ROW_H < nodeListRect.y() || ry > nodeListRect.bottom()) continue;
                    CrowdData.Emitter node = cachedMembers.get(i);
                    boolean sel = node.id.equals(selectedNodeId);
                    boolean hov = Desk.hit(mouseX, mouseY, nodeListRect.x() + 2, ry, rowW, ROW_H - 1);
                    if (sel || hov) {
                        int fillCol = sel ? UiTheme.mix(Desk.bed(), col, 0.25) : UiTheme.mix(Desk.bed(), col, 0.12);
                        PanelSkin.fill(gg, nodeListRect.x() + 2, ry, rowW, ROW_H - 1, fillCol);
                        if (sel) PanelSkin.fill(gg, nodeListRect.x() + 2, ry, 2, ROW_H - 1, col);
                    }
                    String code = SoundDeviceData.nodeLabel(node);
                    if (code.isEmpty()) code = selectedChannel + (i + 1);
                    int codeW = Math.max(20, Desk.fw(code) + 4);
                    PanelSkin.text(gg, code, nodeListRect.x() + 6, ry + 4, col);

                    int bx = (int) Math.floor(node.a[0]);
                    int by = (int) Math.floor(node.a[1] - 0.5);
                    int bz = (int) Math.floor(node.a[2]);
                    int distM = mc.player != null ? (int) Math.round(Math.sqrt(
                            (node.a[0] - px) * (node.a[0] - px)
                            + (node.a[1] - 0.5 - py) * (node.a[1] - 0.5 - py)
                            + (node.a[2] - pz) * (node.a[2] - pz))) : 0;
                    String desc = tr("sound_hub.node_row", mountShort(node.soundMount),
                            (int) Math.round(SoundDeviceData.radius(node)), distM, bx, by, bz);
                    int room = Math.max(24, rowW - codeW - 10);
                    String compact = tr("sound_compact.node", mountShort(node.soundMount),
                            (int) Math.round(SoundDeviceData.radius(node)), distM);
                    PanelSkin.text(gg, Desk.fw(desc) > room ? Desk.cut(compact, room) : desc,
                            nodeListRect.x() + 6 + codeW + 2, ry + 4, sel ? Desk.ink() : UiTheme.text);
                    if (hov && Desk.hit(mouseX, mouseY, nodeListRect.x(), nodeListRect.y(), nodeListRect.w(), nodeListRect.h())
                            && Desk.fw(desc) > room) {
                        setTooltipForNextRenderPass(font.split(Component.literal(code + "  " + desc), Math.min(this.width - 24, 220)));
                    }
                }
            }
        } finally {
            gg.disableScissor();
        }
        Desk.scroll(gg, nodeListRect.right() - 4, nodeListRect.y() + 2, nodeListRect.h() - 4,
                Math.max(1, cachedMembers.size() * ROW_H), scrollOffset);

        // Right column row labels
        UiKit.labeledRow(gg, font, rightRows[2], valueWidth, 4, UiIcons.WORLD_POWER, tr("sound_device.volume"), col, UiTheme.muted);
        UiKit.labeledRow(gg, font, rightRows[3], valueWidth, 4, UiIcons.STAT_AREA, tr("common.radius"), col, UiTheme.muted);

        // Footer global soundscape telemetry
        SoundDevicePlayer.GlobalDiag gdiag = globalDiag;
        String roomLbl = tr("sound_device.room_" + gdiag.roomKey());
        String footer = tr("sound_hub.footer",
                gdiag.totalDevices(), gdiag.activeChannels(),
                gdiag.activeVoices(), gdiag.maxVoices(), roomLbl, gdiag.reverbPct());
        int fy = footerRect.y() + (footerRect.h() - UiKit.FONT_H) / 2;
        UiKit.text(gg, UiKit.ellipsis(font, footer, footerRect.w()), footerRect.x(), fy, UiTheme.muted);
    }
}
