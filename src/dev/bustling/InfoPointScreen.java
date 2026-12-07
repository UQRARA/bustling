package dev.bustling;

import static dev.bustling.Texts.tr;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

final class InfoPointScreen extends UiScreen {
    private static final InfoPoints.Type[] TYPES = InfoPoints.Type.values();
    private static final InfoPoints.SpawnMode[] SPAWN_MODES = InfoPoints.SpawnMode.values();
    private static final int OPTION_HEIGHT = 16;
    private static final int MAX_VISIBLE_OPTIONS = 8;
    private final CrowdEdits.Key key;
    private final Screen parent;
    private UiButton type, duration, targetBtn, spawnModeBtn, routeBtn, loopBtn, menuSource;
    private UiValue weight, radius, yawVal, spawnCountVal, waypointOrderVal;
    private List<SpawnPoints.TargetOption> cachedTargets = List.of();
    private List<String> cachedChains = List.of();
    private int row, activeOption, menuScroll;
    private boolean choosing;
    private InfoPoints.Type layoutType;
    private CrowdData.Emitter displayed;

    InfoPointScreen(CrowdEdits.Key key, Screen parent) {
        super(tr("common.point"));
        this.key = key;
        this.parent = parent;
    }

    @Override protected Screen parentScreen() { return parent; }
    @Override protected int nominalWidth() { return 256; }
    @Override protected int nominalHeight() {
        var current = point();
        var activeType = current == null ? InfoPoints.Type.INTEREST : InfoPoints.type(current);
        return switch (activeType) {
            case SPAWN -> 182;
            case WAYPOINT -> 138;
            default -> 136;
        };
    }
    @Override protected int accentColor() { return 0x8bd8a5; }
    @Override protected int titleIcon() { return UiIcons.ACT_PICK; }
    @Override protected String backgroundMode() { return "point"; }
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
            point.pointYaw = null;
            point.spawnTarget = null;
            point.spawnCount = null;
            point.spawnMode = null;
            point.waypointChain = null;
            point.waypointOrder = null;
            point.waypointClosed = null;
        });
        rebuildLayout();
    }

    @Override protected void buildWidgets() {
        row = panelH >= 105 ? 30 : 24;
        choosing = false;
        menuScroll = 0;
        var current = point();
        layoutType = current == null ? InfoPoints.Type.INTEREST : InfoPoints.type(current);
        int fieldWidth = Math.min(126, (panelW - 26) / 2);

        type = addRenderableWidget(new UiButton(px(panelW - 12 - fieldWidth), py(row), fieldWidth, 16, "", -1,
                UiButton.Style.BUTTON, this::toggleTypeMenu));

        if (layoutType == InfoPoints.Type.SPAWN) {
            yawVal = value(row + 20, fieldWidth, 0, 355, 15,
                    () -> displayed == null ? 0 : InfoPoints.yawDegrees(displayed),
                    input -> save(point -> point.pointYaw = ((input % 360) + 360) % 360), tr("point.spawn_yaw_tip"));
            targetBtn = addRenderableWidget(new UiButton(px(panelW - 12 - fieldWidth), py(row + 40), fieldWidth, 16, "", -1,
                    UiButton.Style.BUTTON, this::toggleTargetMenu));
            spawnCountVal = value(row + 60, fieldWidth, 1, InfoPoints.MAX_SPAWN_COUNT, 1,
                    () -> displayed == null ? 1 : InfoPoints.spawnCount(displayed),
                    input -> save(point -> point.spawnCount = Math.max(1, (int)Math.round(input))), tr("point.spawn_count_tip"));
            spawnModeBtn = addRenderableWidget(new UiButton(px(panelW - 12 - fieldWidth), py(row + 80), fieldWidth, 16, "", -1,
                    UiButton.Style.BUTTON, this::toggleSpawnModeMenu));
            routeBtn = addRenderableWidget(new UiButton(px(panelW - 12 - fieldWidth), py(row + 100), fieldWidth, 16, "", -1,
                    UiButton.Style.BUTTON, this::toggleRouteMenu));
        } else if (layoutType == InfoPoints.Type.WAYPOINT) {
            routeBtn = addRenderableWidget(new UiButton(px(panelW - 12 - fieldWidth), py(row + 20), fieldWidth, 16, "", -1,
                    UiButton.Style.BUTTON, this::toggleRouteMenu));
            waypointOrderVal = value(row + 40, fieldWidth, 1, 512, 1,
                    () -> displayed == null ? 1 : Math.max(1, InfoPoints.waypointOrder(displayed)),
                    input -> save(point -> point.waypointOrder = Math.max(1, (int)Math.round(input))), tr("point.waypoint_order_tip"));
            loopBtn = addRenderableWidget(new UiButton(px(panelW - 12 - fieldWidth), py(row + 60), fieldWidth, 16, "", -1,
                    UiButton.Style.BUTTON, this::toggleLoop).tip(tr("point.waypoint_loop_tip")));
        } else {
            weight = value(row + 20, fieldWidth, 0, 100, 5, () -> displayed == null ? 0 : InfoPoints.weight(displayed) * 100,
                    input -> save(point -> point.pointWeight = input / 100), tr("point.weight_tip"));
            radius = value(row + 40, fieldWidth, 1, InfoPoints.MAX_RADIUS, 1, () -> displayed == null ? 1 : InfoPoints.radius(displayed),
                    input -> save(point -> point.pointRadius = input), tr("point.radius_tip"));
            duration = addRenderableWidget(new UiButton(px(panelW - 12 - fieldWidth), py(row + 60), fieldWidth, 16, "", -1,
                    UiButton.Style.BUTTON, () -> choose(duration, durationIndex())));
        }
        sync();
    }

    private void rebuildLayout() {
        if (minecraft != null) init(minecraft, width, height);
    }

    private void toggleTypeMenu() {
        if (displayed == null) return;
        choose(type, InfoPoints.type(displayed).ordinal());
    }

    private void toggleTargetMenu() {
        if (displayed == null || cachedTargets.isEmpty()) return;
        String current = SpawnPoints.resolveTargetKey(PointCoverage.owner(displayed), displayed.spawnTarget);
        int selected = 0;
        for (int i = 0; i < cachedTargets.size(); i++) {
            if (cachedTargets.get(i).key().equals(current)) { selected = i; break; }
        }
        choose(targetBtn, selected);
    }

    private void toggleSpawnModeMenu() {
        if (displayed == null) return;
        choose(spawnModeBtn, InfoPoints.spawnMode(displayed).ordinal());
    }

    private void toggleRouteMenu() {
        if (displayed == null) return;
        if (layoutType != InfoPoints.Type.SPAWN && cachedChains.isEmpty()) return;
        String chain = InfoPoints.waypointChain(displayed);
        int selected = 0;
        if (layoutType == InfoPoints.Type.SPAWN) {
            if (InfoPoints.spawnMode(displayed) == InfoPoints.SpawnMode.ROUTE && chain != null) {
                int idx = cachedChains.indexOf(chain);
                if (idx >= 0) selected = idx + 1;
            }
        } else {
            selected = chain == null ? 0 : Math.max(0, cachedChains.indexOf(chain));
        }
        choose(routeBtn, selected);
    }

    private void toggleLoop() {
        if (displayed == null || !ClientCrowdStore.planningReady()) return;
        String chain = InfoPoints.waypointChain(displayed);
        var owner = SpawnPoints.chainOwner(displayed);
        boolean closed = !SpawnPoints.isClosedChain(owner, displayed.dim, chain);
        SpawnPoints.setChainClosed(owner, displayed.dim, chain, closed);
        CrowdData.save();
    }

    private void choose(UiButton source, int selected) {
        choosing = !choosing || menuSource != source;
        menuSource = source;
        activeOption = Math.max(0, Math.min(selected, Math.max(0, optionCount() - 1)));
        menuScroll = Math.max(0, Math.min(activeOption - MAX_VISIBLE_OPTIONS + 1, Math.max(0, optionCount() - MAX_VISIBLE_OPTIONS)));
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

    private int optionCount() {
        if (menuSource == duration) return InfoPoints.STAY_SECONDS.length;
        if (menuSource == targetBtn) return cachedTargets.size();
        if (menuSource == spawnModeBtn) return SPAWN_MODES.length;
        if (menuSource == routeBtn) return layoutType == InfoPoints.Type.SPAWN ? cachedChains.size() + 1 : cachedChains.size();
        return TYPES.length;
    }

    private int visibleOptions() {
        return Math.min(MAX_VISIBLE_OPTIONS, optionCount());
    }

    private int optionsY() {
        int below = menuSource.getY() + menuSource.getHeight() + 2;
        int needed = visibleOptions() * OPTION_HEIGHT;
        return below + needed <= height - 2 ? below : Math.max(2, menuSource.getY() - needed - 2);
    }

    private void selectOption(int index) {
        choosing = false;
        if (menuSource == duration) {
            save(point -> point.pointStay = InfoPoints.STAY_SECONDS[index]);
        } else if (menuSource == targetBtn) {
            if (index >= 0 && index < cachedTargets.size()) {
                String key = cachedTargets.get(index).key();
                save(point -> point.spawnTarget = key);
            }
        } else if (menuSource == spawnModeBtn) {
            var nextMode = SPAWN_MODES[index];
            save(point -> {
                point.spawnMode = nextMode.key();
                if (nextMode == InfoPoints.SpawnMode.ROUTE && InfoPoints.waypointChain(point) == null) {
                    var owner = PointCoverage.owner(point);
                    var chainOwner = owner != null ? owner : SpawnPoints.chainOwner(point);
                    var chains = SpawnPoints.availableChains(chainOwner, point.dim);
                    if (!chains.isEmpty()) point.waypointChain = chains.getFirst();
                }
            });
        } else if (menuSource == routeBtn) {
            if (layoutType == InfoPoints.Type.SPAWN) {
                if (index == 0) {
                    save(point -> {
                        point.waypointChain = null;
                        if (InfoPoints.spawnMode(point) == InfoPoints.SpawnMode.ROUTE) {
                            point.spawnMode = InfoPoints.SpawnMode.STANDARD.key();
                        }
                    });
                } else if (index - 1 < cachedChains.size()) {
                    String chain = cachedChains.get(index - 1);
                    save(point -> {
                        point.waypointChain = chain;
                        point.spawnMode = InfoPoints.SpawnMode.ROUTE.key();
                    });
                }
            } else if (index >= 0 && index < cachedChains.size()) {
                String chain = cachedChains.get(index);
                save(point -> point.waypointChain = chain);
            }
        } else {
            var nextType = TYPES[index];
            save(point -> {
                point.pointType = nextType.key();
                if (nextType == InfoPoints.Type.SPAWN) {
                    if (point.spawnMode == null) point.spawnMode = InfoPoints.SpawnMode.STANDARD.key();
                    if (point.spawnCount == null) point.spawnCount = 1;
                    if (point.pointYaw == null) point.pointYaw = 0d;
                } else if (nextType == InfoPoints.Type.WAYPOINT) {
                    var owner = SpawnPoints.chainOwner(point);
                    if (!InfoPoints.validChain(point.waypointChain)) {
                        String free = SpawnPoints.nextFreeChain(owner, point.dim);
                        point.waypointChain = free != null ? free : "A";
                    }
                    if (point.waypointOrder == null || point.waypointOrder < 1) {
                        point.waypointOrder = SpawnPoints.nextOrder(owner, point.dim, point.waypointChain);
                    }
                }
            });
            rebuildLayout();
        }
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
        var selected = next == null ? InfoPoints.Type.INTEREST : InfoPoints.type(next);
        if (next != null && selected != layoutType) {
            rebuildLayout();
            return;
        }
        boolean ready = next != null && ClientCrowdStore.planningReady();
        String reason = tr("planner.syncing");
        type.setMessage(Component.literal(tr("point." + selected.key()) + "  ▾"));
        type.accent(selected.color);
        type.tip(tr("point." + selected.key() + "_tip"));
        type.lock(!ready, reason);
        if (!ready) choosing = false;

        if (layoutType == InfoPoints.Type.SPAWN) {
            var owner = next == null ? null : PointCoverage.owner(next);
            var chainOwner = owner != null || next == null ? owner : SpawnPoints.chainOwner(next);
            cachedTargets = owner == null ? List.of() : SpawnPoints.targetOptions(owner);
            cachedChains = next == null ? List.of() : SpawnPoints.availableChains(chainOwner, next.dim);
            yawVal.lock(!ready, reason);
            spawnCountVal.lock(!ready, reason);

            String targetLabel = tr("point.spawn_no_area");
            if (owner != null) {
                String resolved = SpawnPoints.resolveTargetKey(owner, next.spawnTarget);
                if (cachedTargets.isEmpty()) targetLabel = tr("point.spawn_no_target");
                else {
                    targetLabel = cachedTargets.getFirst().label();
                    for (var opt : cachedTargets) {
                        if (opt.key().equals(resolved)) { targetLabel = opt.label(); break; }
                    }
                }
            }
            targetBtn.setMessage(Component.literal(UiKit.ellipsis(font, targetLabel, targetBtn.getWidth() - 18) + "  ▾"));
            targetBtn.lock(!ready || owner == null || cachedTargets.isEmpty(),
                    !ready ? reason : tr("point.unreachable"));

            var mode = next == null ? InfoPoints.SpawnMode.STANDARD : InfoPoints.spawnMode(next);
            spawnModeBtn.setMessage(Component.literal(tr("point.spawn_mode_" + mode.key()) + "  ▾"));
            spawnModeBtn.lock(!ready, reason);

            routeBtn.visible = true;
            String chain = next == null ? null : InfoPoints.waypointChain(next);
            String routeLabel = cachedChains.isEmpty() ? tr("point.no_routes")
                    : mode == InfoPoints.SpawnMode.ROUTE && chain != null && cachedChains.contains(chain) ? chain
                    : tr("point.route_none");
            routeBtn.setMessage(Component.literal(routeLabel + "  ▾"));
            routeBtn.lock(!ready || cachedChains.isEmpty(), !ready ? reason : tr("point.no_routes"));
        } else if (layoutType == InfoPoints.Type.WAYPOINT) {
            var letters = new ArrayList<String>(26);
            for (char c = 'A'; c <= 'Z'; c++) letters.add(String.valueOf(c));
            cachedChains = letters;
            String chain = next == null ? "A" : InfoPoints.waypointChain(next);
            routeBtn.setMessage(Component.literal(tr("point.route_name", chain == null ? "A" : chain) + "  ▾"));
            routeBtn.lock(!ready, reason);
            waypointOrderVal.lock(!ready, reason);
            var owner = next == null ? null : SpawnPoints.chainOwner(next);
            int chainSize = next == null || chain == null ? 0 : SpawnPoints.waypoints(owner, next.dim, chain).size();
            boolean closed = chain != null && SpawnPoints.isClosedChain(owner, next.dim, chain);
            loopBtn.setSelected(closed);
            loopBtn.setMessage(Component.literal(tr(closed ? "point.waypoint_loop_on" : "point.waypoint_loop_off")));
            loopBtn.lock(!ready || chainSize < 3, !ready ? reason : tr("point.waypoint_loop_need"));
        } else {
            weight.lock(!ready, reason);
            radius.lock(!ready, reason);
            duration.visible = selected == InfoPoints.Type.INTEREST;
            duration.setMessage(Component.literal(durationLabel(InfoPoints.STAY_SECONDS[durationIndex()]) + "  ▾"));
            duration.lock(!ready, reason);
            if (menuSource == duration && !duration.visible) choosing = false;
        }
    }

    @Override protected void drawContent(GuiGraphics graphics, int mouseX, int mouseY, float frame) {
        sync();
        label(graphics, row, "point.type", UiIcons.ACT_PICK);
        if (layoutType == InfoPoints.Type.SPAWN) {
            label(graphics, yawVal.getY() - top, "point.spawn_yaw", UiIcons.SPAWN_YAW);
            label(graphics, targetBtn.getY() - top, "point.spawn_target", UiIcons.STAT_PEOPLE);
            label(graphics, spawnCountVal.getY() - top, "point.spawn_count", UiIcons.PARAM_DENSITY);
            label(graphics, spawnModeBtn.getY() - top, "point.spawn_mode", UiIcons.MODE_WALK);
            if (routeBtn.visible) label(graphics, routeBtn.getY() - top, "point.spawn_route", UiIcons.MODE_PATH);
            if (displayed != null && !PointCoverage.reachable(displayed) && panelH >= 105) {
                UiKit.text(graphics, tr("point.unreachable"), px(12),
                        (routeBtn.visible ? routeBtn : spawnModeBtn).getY() + 18, InfoPoints.UNREACHABLE_COLOR);
            }
        } else if (layoutType == InfoPoints.Type.WAYPOINT) {
            label(graphics, routeBtn.getY() - top, "point.waypoint_chain", UiIcons.MODE_PATH);
            label(graphics, waypointOrderVal.getY() - top, "point.waypoint_order", UiIcons.WAYPOINT_ORDER);
            label(graphics, loopBtn.getY() - top, "point.waypoint_loop", UiIcons.ACT_RESET);
            if (displayed != null && !PointCoverage.reachable(displayed) && panelH >= 105) {
                UiKit.text(graphics, tr("point.unreachable"), px(12), loopBtn.getY() + 18, InfoPoints.UNREACHABLE_COLOR);
            }
        } else {
            label(graphics, weight.getY() - top, "point.weight", UiIcons.PARAM_DENSITY);
            label(graphics, radius.getY() - top, "point.radius", UiIcons.STAT_AREA);
            if (duration.visible) label(graphics, duration.getY() - top, "point.duration", UiIcons.BEHAVIOR_SLOW);
            if (displayed != null && !PointCoverage.reachable(displayed) && panelH >= 105) {
                UiKit.text(graphics, tr("point.unreachable"), px(12), (duration.visible ? duration : radius).getY() + 18, InfoPoints.UNREACHABLE_COLOR);
            }
        }
    }

    @Override protected void drawOverlay(GuiGraphics graphics, int mouseX, int mouseY) {
        if (!choosing || optionCount() == 0) return;
        graphics.flush();
        int x = menuSource.getX(), y = optionsY(), w = menuSource.getWidth();
        int count = visibleOptions();
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(0, 0, 400);
            graphics.fill(x - 1, y - 1, x + w + 1, y + count * OPTION_HEIGHT + 1, 0xff141922);
            for (int rowIdx = 0; rowIdx < count; rowIdx++) {
                int i = menuScroll + rowIdx;
                int y0 = y + rowIdx * OPTION_HEIGHT;
                boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y0 && mouseY < y0 + OPTION_HEIGHT;
                graphics.fill(x, y0, x + w, y0 + OPTION_HEIGHT, hovered || i == activeOption ? 0xff506371 : 0xff29323d);
                int color = optionColor(i);
                String label = optionLabel(i);
                graphics.fill(x + 4, y0 + 5, x + 9, y0 + 10, 0xff000000 | color);
                UiKit.text(graphics, UiKit.ellipsis(font, label, w - 19), x + 15, y0 + 4, UiTheme.text);
            }
            graphics.flush();
        } finally {
            graphics.pose().popPose();
        }
    }

    private int optionColor(int index) {
        if (menuSource == type) return TYPES[index].color;
        if (menuSource == targetBtn && index < cachedTargets.size()) {
            return cachedTargets.get(index).team() ? 0xe0bc69 : accent;
        }
        if (menuSource == routeBtn) return 0xf2f4f8;
        return accent;
    }

    private String optionLabel(int index) {
        if (menuSource == duration) return durationLabel(InfoPoints.STAY_SECONDS[index]);
        if (menuSource == targetBtn) return cachedTargets.get(index).label();
        if (menuSource == spawnModeBtn) return tr("point.spawn_mode_" + SPAWN_MODES[index].key());
        if (menuSource == routeBtn) {
            if (layoutType == InfoPoints.Type.SPAWN) {
                return index == 0 ? tr("point.route_none") : cachedChains.get(index - 1);
            }
            return tr("point.route_name", cachedChains.get(index));
        }
        return tr("point." + TYPES[index].key());
    }

    @Override protected void drawTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
        if (!choosing) super.drawTooltips(graphics, mouseX, mouseY);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (!choosing) return super.mouseClicked(x, y, button);
        int top = optionsY();
        int count = visibleOptions();
        if (button == 0 && x >= menuSource.getX() && x < menuSource.getX() + menuSource.getWidth()
                && y >= top && y < top + count * OPTION_HEIGHT) {
            selectOption(menuScroll + (int)((y - top) / OPTION_HEIGHT));
        } else choosing = false;
        return true;
    }

    @Override public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (choosing && optionCount() > MAX_VISIBLE_OPTIONS && scrollY != 0) {
            menuScroll = Math.clamp(menuScroll + (scrollY > 0 ? -1 : 1), 0, optionCount() - MAX_VISIBLE_OPTIONS);
            return true;
        }
        return super.mouseScrolled(x, y, scrollX, scrollY);
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (!choosing) return super.keyPressed(key, scan, modifiers);
        int total = optionCount();
        if (total == 0) { choosing = false; return true; }
        switch (key) {
            case GLFW.GLFW_KEY_UP -> activeOption = Math.floorMod(activeOption - 1, total);
            case GLFW.GLFW_KEY_DOWN -> activeOption = (activeOption + 1) % total;
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> selectOption(activeOption);
            case GLFW.GLFW_KEY_ESCAPE -> choosing = false;
            default -> { return false; }
        }
        if (activeOption < menuScroll) menuScroll = activeOption;
        else if (activeOption >= menuScroll + MAX_VISIBLE_OPTIONS) menuScroll = activeOption - MAX_VISIBLE_OPTIONS + 1;
        return true;
    }

    private void label(GuiGraphics graphics, int y, String key, int icon) {
        UiKit.icon(graphics, icon, px(12), py(y + 3), accent);
        UiKit.text(graphics, tr(key), px(29), py(y + 5), UiTheme.muted);
    }
}
