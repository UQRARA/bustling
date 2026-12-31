package dev.bustling;

import static dev.bustling.Texts.tr;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ObjDoubleConsumer;
import java.util.function.ToDoubleFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

public final class DiffuserScreen extends UiScreen {
    private final String emitterId;
    private final Screen parent;
    private final List<UiValue> fields = new ArrayList<>();
    private UiButton walk, redstone;
    private UiRect leftCard = UiRect.EMPTY;
    private UiRect rightCard = UiRect.EMPTY;
    private UiRect footerRule = UiRect.EMPTY;
    private UiRect footerRect = UiRect.EMPTY;
    private UiRect[] leftRows = new UiRect[0];
    private UiRect[] rightRows = new UiRect[0];
    private int valueWidth;
    private CrowdData.Emitter displayed;

    private DiffuserScreen(String emitterId, Screen parent) {
        super(tr("common.device"));
        this.emitterId = emitterId;
        this.parent = parent;
    }

    public static void open(String emitterId) {
        open(emitterId, null);
    }

    static void open(String emitterId, Screen parent) {
        Minecraft.getInstance().setScreen(new DiffuserScreen(emitterId, parent));
    }

    @Override protected Screen parentScreen() { return parent; }

    CrowdData.Emitter emitter() {
        for (CrowdData.Emitter e : CrowdData.EMITTERS) {
            if (DiffuserData.isDiffuser(e) && emitterId.equals(e.id)) return e;
        }
        return null;
    }

    @Override protected int accentColor() { return 0xC193F3; }
    @Override protected String backgroundMode() { return "diffuser"; }
    @Override protected int titleIcon() { return UiIcons.DIFFUSER; }
    @Override protected boolean canReset() { return emitter() != null; }
    @Override protected String resetLockReason() { return tr("device.sync_wait"); }

    @Override protected void resetDefaults() {
        CrowdData.Emitter e = emitter();
        if (e != null) {
            DiffuserData.reset(e);
            if (ClientCrowdStore.supportsDevicePower() && Boolean.TRUE.equals(e.redstoneControlled)) {
                e.redstoneControlled = false;
                e.enabled = true;
                e.redstonePower = 0;
            }
            CrowdPresence.markInteractiveEdit();
            CrowdData.save();
        }
    }

    @Override protected void buildWidgets() {
        fields.clear();
        UiRect area = bodyRect;
        footerRect = area.bottomSlice(13);
        area = area.trimBottom(13, UiMetrics.GAP_TIGHT);
        footerRule = area.bottomSlice(2);
        area = area.trimBottom(2, UiMetrics.GAP_TIGHT);

        // Clean full-width bottom bar for redstone control (auto-scales by signal strength 1..15, OFF when unpowered)
        int redBarH = UiMetrics.ROW_H;
        UiRect redBar = area.bottomSlice(redBarH);
        area = area.trimBottom(redBarH, UiMetrics.GAP);

        UiRect[] cols = area.columns(2, UiMetrics.GAP);
        leftCard = cols[0];
        rightCard = cols[1];

        UiRect leftInner = leftCard.inset(UiMetrics.PAD_COMPACT);
        UiRect rightInner = rightCard.inset(UiMetrics.PAD_COMPACT);
        int rowGap = leftInner.h() >= 76 ? UiMetrics.GAP : UiMetrics.GAP_TIGHT;
        leftRows = leftInner.rows(3, rowGap);
        rightRows = rightInner.rows(3, rowGap);
        valueWidth = Compat1201.clamp(leftInner.w() - 52, 46, 68);

        addField(leftRows[0], DiffuserData.MIN_RADIUS, DiffuserData.MAX_RADIUS, 1, 1,
                e -> e.diffuserRadius, (e, v) -> e.diffuserRadius = v, tr("device.radius_tip"));
        addField(rightRows[0], 0, 200, 1, 0,
                DensityMath::effective, DensityMath::set, tr("device.density_tip")).fractional();
        addField(leftRows[1], 0, DiffuserData.MAX_TOTAL, 1, 0,
                e -> e.diffuserLimit, (e, v) -> e.diffuserLimit = (int) v, tr("common.population_limit"));
        addField(rightRows[1], 0, 2, .1, 1, e -> e.stepHeight, (e, v) -> e.stepHeight = v, tr("common.step_tip"));
        addField(leftRows[2], 0, 4, .1, 1, e -> e.diffuserDecay, (e, v) -> e.diffuserDecay = v, tr("device.falloff_tip"));

        UiRect walkRow = rightRows[2];
        int btnH = Math.min(UiMetrics.ROW_H, Math.max(13, walkRow.h()));
        walk = new UiButton(walkRow.x(), walkRow.y() + (walkRow.h() - btnH) / 2, walkRow.w(), btnH,
                tr("common.editor"), UiIcons.MODE_WALK, UiButton.Style.BUTTON, this::openWalk).tip(tr("device.edit_tip"));
        addRenderableWidget(walk);

        redstone = new UiButton(redBar.x(), redBar.y(), redBar.w(), redBar.h(),
                tr("device.redstone"), UiIcons.WORLD_POWER, UiButton.Style.ROW, false, true, this::toggleRedstone)
                .accent(accent).tip(tr("device.redstone_auto_tip"));
        addRenderableWidget(redstone);

        syncControls();
    }

    private UiValue addField(UiRect row, double min, double max, double step, int decimals,
                             ToDoubleFunction<CrowdData.Emitter> get, ObjDoubleConsumer<CrowdData.Emitter> set, String tip) {
        int h = Math.min(UiMetrics.ROW_H, Math.max(13, row.h()));
        int y = row.y() + (row.h() - h) / 2;
        UiValue field = new UiValue(row.right() - valueWidth, y, valueWidth, h, min, max, step,
                () -> {
                    CrowdData.Emitter e = emitter();
                    return e == null ? 0 : get.applyAsDouble(e);
                },
                v -> {
                    CrowdData.Emitter e = emitter();
                    if (e == null || displayed != e) return;
                    set.accept(e, v);
                    DiffuserData.refresh(e);
                    CrowdPresence.markInteractiveEdit();
                    CrowdData.save();
                }, decimals, valueWidth < 58).tip(tip);
        fields.add(field);
        addRenderableWidget(field);
        return field;
    }

    private void openWalk() {
        CrowdData.Emitter e = emitter();
        if (e == null) return;
        setFocused(null);
        EditTool.selectDiffuser(e);
        EditTool.selectMode = false;
        EditTool.groundMode = false;
        Minecraft.getInstance().setScreen(new EditScreen(this));
    }

    private void toggleRedstone() {
        CrowdData.Emitter e = emitter();
        if (e == null || !ClientCrowdStore.supportsDevicePower()) return;
        boolean next = !Boolean.TRUE.equals(e.redstoneControlled);
        e.redstoneControlled = next;
        e.redstoneTiered = null;
        if (next) {
            // Default OFF until powered; server immediately reads live signal strength
            e.enabled = false;
            e.redstonePower = 0;
        } else {
            e.enabled = true;
            e.redstonePower = 0;
        }
        CrowdPresence.markInteractiveEdit();
        CrowdData.save();
    }

    private void syncControls() {
        CrowdData.Emitter e = emitter();
        if (displayed != e) cancelFocusedValue();
        displayed = e;
        for (UiValue field : fields) field.lock(e == null, tr("device.sync_wait"));
        walk.lock(e == null, tr("device.sync_wait"));
        boolean redOn = e != null && Boolean.TRUE.equals(e.redstoneControlled);
        redstone.setSelected(redOn);
        redstone.lock(e == null || !ClientCrowdStore.supportsDevicePower(),
                e == null ? tr("device.sync_wait") : tr("device.redstone_unavailable"));
    }

    @Override protected void drawContent(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        syncControls();
        UiKit.sectionCard(gg, leftCard, -1);
        UiKit.sectionCard(gg, rightCard, -1);
        UiKit.rule(gg, footerRule.x(), footerRule.y(), footerRule.w());

        UiKit.labeledRow(gg, font, leftRows[0], valueWidth, 4, UiIcons.STAT_AREA, tr("common.radius"), accent, UiTheme.muted);
        UiKit.labeledRow(gg, font, rightRows[0], valueWidth, 4, UiIcons.PARAM_DENSITY, tr("common.density"), accent, UiTheme.muted);
        UiKit.labeledRow(gg, font, leftRows[1], valueWidth, 4, UiIcons.STAT_PEOPLE, tr("common.total"), accent, UiTheme.muted);
        UiKit.labeledRow(gg, font, rightRows[1], valueWidth, 4, UiIcons.STEP_HEIGHT, tr("common.step"), accent, UiTheme.muted);
        UiKit.labeledRow(gg, font, leftRows[2], valueWidth, 4, UiIcons.FALLOFF, tr("device.falloff"), accent, UiTheme.muted);

        int fy = footerRect.y() + (footerRect.h() - UiKit.FONT_H) / 2;
        int rightReserve = 0;
        if (displayed != null && Boolean.TRUE.equals(displayed.redstoneControlled)) {
            int p = Compat1201.clamp(displayed.redstonePower, 0, 15);
            boolean on = displayed.enabled && p > 0;
            String pwr = on
                    ? tr("device.signal_tier", p, DiffuserData.signalPercent(p))
                    : tr("device.await_power");
            int badgeColor = UiStyle.orbit() ? (on ? 0x12695f : 0x9f431b)
                    : (on ? 0x75f3a2 : 0xe8a962);
            rightReserve = UiKit.badge(gg, font, footerRect.right(), footerRect.y() + 1, pwr, badgeColor) + UiMetrics.GAP;
        }
        int planned = displayed == null ? 0 : DiffuserData.effectiveCount(displayed);
        String state = displayed == null ? tr("device.sync_wait") : tr("common.planned", planned);
        UiKit.text(gg, UiKit.ellipsis(font, state, Math.max(0, footerRect.w() - rightReserve)),
                footerRect.x(), fy, UiTheme.muted);
    }
}
