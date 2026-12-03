package dev.bustling;

import static dev.bustling.Texts.tr;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;

final class InfoPointScreen extends UiScreen {
    private static final InfoPoints.Type[] TYPES = InfoPoints.Type.values();
    private static final int OPTION_HEIGHT = 16;
    private static final ResourceLocation BACKDROP = ResourceLocation.fromNamespaceAndPath("bustling", "textures/gui/background_point.png");
    private final CrowdEdits.Key key;
    private final Screen parent;
    private UiButton type, duration, menuSource;
    private UiValue weight, radius;
    private int row, activeOption;
    private boolean choosing;
    private CrowdData.Emitter displayed;

    InfoPointScreen(CrowdEdits.Key key, Screen parent) {
        super(tr("common.point"));
        this.key = key;
        this.parent = parent;
    }

    @Override protected Screen parentScreen() { return parent; }
    @Override protected int nominalWidth() { return 236; }
    @Override protected int nominalHeight() { return 136; }
    @Override protected int accentColor() { return 0x8bd8a5; }
    @Override protected int titleIcon() { return UiIcons.ACT_PICK; }
    @Override protected void drawModeBackground(GuiGraphics graphics) {
        graphics.setColor(1, 1, 1, 1);
        graphics.blit(BACKDROP, px(4), py(23), 4f, 23f, panelW - 8, panelH - 27, FRAME_W, FRAME_H);
    }
    @Override protected boolean canReset() { return point() != null && ClientCrowdStore.planningReady(); }

    private CrowdData.Emitter point() {
        for (var row : CrowdData.EMITTERS) {
            if (InfoPoints.isPoint(row) && key.equals(CrowdEdits.key(row))) return row;
        }
        return null;
    }

    private void save(java.util.function.Consumer<CrowdData.Emitter> update) {
        var point = point();
        if (point == null || point != displayed || !ClientCrowdStore.planningReady()) return;
        update.accept(point);
        CrowdData.save();
    }

    @Override protected void resetDefaults() {
        save(point -> {
            point.pointType = null;
            point.pointWeight = null;
            point.pointRadius = null;
            point.pointStay = null;
        });
    }

    @Override protected void buildWidgets() {
        row = panelH >= 105 ? 30 : 24;
        choosing = false;
        int fieldWidth = Math.min(104, (panelW - 26) / 2);
        type = addRenderableWidget(new UiButton(px(panelW - 12 - fieldWidth), py(row), fieldWidth, 16, "", -1,
                UiButton.Style.BUTTON, this::toggleTypeMenu));
        weight = value(row + 20, fieldWidth, 0, 100, 5, () -> displayed == null ? 0 : InfoPoints.weight(displayed) * 100,
                input -> save(point -> point.pointWeight = input / 100), tr("point.weight_tip"));
        radius = value(row + 40, fieldWidth, 1, InfoPoints.MAX_RADIUS, 1, () -> displayed == null ? 1 : InfoPoints.radius(displayed),
                input -> save(point -> point.pointRadius = input), tr("point.radius_tip"));
        duration = addRenderableWidget(new UiButton(px(panelW - 12 - fieldWidth), py(row + 60), fieldWidth, 16, "", -1,
                UiButton.Style.BUTTON, () -> choose(duration, durationIndex())));
        sync();
    }

    private void toggleTypeMenu() {
        if (displayed == null) return;
        choose(type, InfoPoints.type(displayed).ordinal());
    }

    private void choose(UiButton source, int selected) {
        choosing = !choosing || menuSource != source;
        menuSource = source;
        activeOption = selected;
    }

    private int durationIndex() {
        if (displayed != null) for (int i = 0; i < InfoPoints.STAY_SECONDS.length; i++) {
            if (InfoPoints.STAY_SECONDS[i] == InfoPoints.stay(displayed)) return i;
        }
        return 0;
    }

    private static String durationLabel(int seconds) {
        return seconds == 0 ? tr("point.long_stay") : tr("point.seconds", seconds);
    }

    private int optionCount() { return menuSource == duration ? InfoPoints.STAY_SECONDS.length : TYPES.length; }

    private int optionsY() {
        int below = menuSource.getY() + menuSource.getHeight() + 2;
        int needed = optionCount() * OPTION_HEIGHT;
        return below + needed <= height - 2 ? below : Math.max(2, menuSource.getY() - needed - 2);
    }

    private void selectType(int index) {
        choosing = false;
        if (menuSource == duration) save(point -> point.pointStay = InfoPoints.STAY_SECONDS[index]);
        else save(point -> point.pointType = TYPES[index].key());
    }

    private UiValue value(int y, int w, int min, int max, int step, DoubleSupplier read, DoubleConsumer write, String tip) {
        return addRenderableWidget(new UiValue(px(panelW - 12 - w), py(y), w, 16, min, max, step, read, write, 0).tip(tip));
    }

    private void sync() {
        var next = point();
        if (next != displayed) {
            cancelFocusedValue();
            choosing = false;
        }
        displayed = next;
        boolean ready = next != null && ClientCrowdStore.planningReady();
        String reason = tr("planner.syncing");
        var selected = next == null ? InfoPoints.Type.INTEREST : InfoPoints.type(next);
        type.setMessage(Component.literal(tr("point." + selected.key()) + "  ▾"));
        type.accent(selected.color);
        type.tip(tr("point." + selected.key() + "_tip"));
        type.lock(!ready, reason);
        if (!ready) choosing = false;
        weight.lock(!ready, reason);
        radius.lock(!ready, reason);
        duration.visible = selected == InfoPoints.Type.INTEREST;
        duration.setMessage(Component.literal(durationLabel(InfoPoints.STAY_SECONDS[durationIndex()]) + "  ▾"));
        duration.lock(!ready, reason);
        if (menuSource == duration && !duration.visible) choosing = false;
    }

    @Override protected void drawContent(GuiGraphics graphics, int mouseX, int mouseY, float frame) {
        sync();
        label(graphics, row, "point.type", UiIcons.ACT_PICK);
        label(graphics, weight.getY() - top, "point.weight", UiIcons.PARAM_DENSITY);
        label(graphics, radius.getY() - top, "point.radius", UiIcons.STAT_AREA);
        if (duration.visible) label(graphics, duration.getY() - top, "point.duration", UiIcons.BEHAVIOR_SLOW);
        if (displayed != null && !PointCoverage.reachable(displayed) && panelH >= 105) {
            UiKit.text(graphics, tr("point.unreachable"), px(12), (duration.visible ? duration : radius).getY() + 18, InfoPoints.UNREACHABLE_COLOR);
        }
    }

    @Override protected void drawOverlay(GuiGraphics graphics, int mouseX, int mouseY) {
        if (!choosing) return;
        graphics.flush();
        int x = menuSource.getX(), y = optionsY(), w = menuSource.getWidth();
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(0, 0, 400);
            graphics.fill(x - 1, y - 1, x + w + 1, y + optionCount() * OPTION_HEIGHT + 1, 0xff141922);
            for (int i = 0; i < optionCount(); i++) {
                int y0 = y + i * OPTION_HEIGHT;
                boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y0 && mouseY < y0 + OPTION_HEIGHT;
                graphics.fill(x, y0, x + w, y0 + OPTION_HEIGHT, hovered || i == activeOption ? 0xff506371 : 0xff29323d);
                int color = menuSource == duration ? accent : TYPES[i].color;
                String label = menuSource == duration ? durationLabel(InfoPoints.STAY_SECONDS[i]) : tr("point." + TYPES[i].key());
                graphics.fill(x + 4, y0 + 5, x + 9, y0 + 10, 0xff000000 | color);
                UiKit.text(graphics, UiKit.ellipsis(font, label, w - 19), x + 15, y0 + 4, UiTheme.text);
            }
            graphics.flush();
        } finally {
            graphics.pose().popPose();
        }
    }

    @Override protected void drawTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
        if (!choosing) super.drawTooltips(graphics, mouseX, mouseY);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (!choosing) return super.mouseClicked(x, y, button);
        int top = optionsY();
        if (button == 0 && x >= menuSource.getX() && x < menuSource.getX() + menuSource.getWidth()
                && y >= top && y < top + optionCount() * OPTION_HEIGHT) selectType((int)((y - top) / OPTION_HEIGHT));
        else choosing = false;
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (!choosing) return super.keyPressed(key, scan, modifiers);
        switch (key) {
            case GLFW.GLFW_KEY_UP -> activeOption = Math.floorMod(activeOption - 1, optionCount());
            case GLFW.GLFW_KEY_DOWN -> activeOption = (activeOption + 1) % optionCount();
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> selectType(activeOption);
            case GLFW.GLFW_KEY_ESCAPE -> choosing = false;
            default -> { return false; }
        }
        return true;
    }

    private void label(GuiGraphics graphics, int y, String key, int icon) {
        UiKit.icon(graphics, icon, px(12), py(y + 3), accent);
        UiKit.text(graphics, tr(key), px(29), py(y + 5), UiTheme.muted);
    }
}
