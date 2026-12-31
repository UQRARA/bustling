package dev.bustling;

import dev.bustling.InfoPoints.SpawnMode;
import dev.bustling.InfoPoints.Type;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

final class InfoPointScreen extends UiScreen {
    private static final InfoPoints.Type[] TYPES = Type.values();
    private static final InfoPoints.SpawnMode[] SPAWN_MODES = SpawnMode.values();
    private static final int OPTION_HEIGHT = 16;
    private static final int MAX_VISIBLE_OPTIONS = 8;
    private final CrowdEdits.Key key;
    private final Screen parent;
    private UiButton type;
    private UiButton duration;
    private UiButton targetBtn;
    private UiButton spawnModeBtn;
    private UiButton routeBtn;
    private UiButton loopBtn;
    private UiButton menuSource;
    private UiValue weight;
    private UiValue radius;
    private UiValue yawVal;
    private UiValue spawnCountVal;
    private UiValue waypointOrderVal;
    private List<SpawnPoints.TargetOption> cachedTargets = List.of();
    private List<String> cachedChains = List.of();
    private UiRect formCard = UiRect.EMPTY;
    private UiRect warnRect = UiRect.EMPTY;
    private UiRect[] rows = new UiRect[0];
    private int fieldWidth;
    private int activeOption;
    private int menuScroll;
    private boolean choosing;
    private InfoPoints.Type layoutType;
    private CrowdData.Emitter displayed;

    InfoPointScreen(CrowdEdits.Key var1, Screen var2) {
        super(Texts.tr("common.point"));
        this.key = var1;
        this.parent = var2;
    }

    protected Screen parentScreen() {
        return this.parent;
    }

    protected int nominalWidth() {
        return 262;
    }

    protected int nominalHeight() {
        CrowdData.Emitter var1 = this.point();
        InfoPoints.Type var2 = var1 == null ? Type.INTEREST : InfoPoints.type(var1);
        short var10000;
        switch (var2) {
            case SPAWN:
                var10000 = 186;
                break;
            case WAYPOINT:
                var10000 = 142;
                break;
            default:
                var10000 = 142;
        }

        return var10000;
    }

    protected int accentColor() {
        return 9164965;
    }

    protected int titleIcon() {
        return 16;
    }

    protected String backgroundMode() {
        return "point";
    }

    protected boolean canReset() {
        return this.point() != null && ClientCrowdStore.planningReady();
    }

    private CrowdData.Emitter point() {
        for(Object var2 : CrowdData.EMITTERS) {
            if (InfoPoints.isPoint((CrowdData.Emitter)var2) && this.key.equals(CrowdEdits.key((CrowdData.Emitter)var2))) {
                return (CrowdData.Emitter)var2;
            }
        }

        return null;
    }

    private void save(Consumer<CrowdData.Emitter> var1) {
        CrowdData.Emitter var2 = this.point();
        if (var2 != null && var2 == this.displayed && ClientCrowdStore.planningReady()) {
            var1.accept(var2);
            CrowdPresence.markInteractiveEdit();
            CrowdData.save();
        }
    }

    private void deleteCurrentPoint() {
        CrowdData.Emitter target = this.point();
        if (target == null || !ClientCrowdStore.planningReady()) return;
        CrowdData.Emitter wpOwner = InfoPoints.isWaypoint(target) ? SpawnPoints.chainOwner(target) : null;
        String wpChain = InfoPoints.isWaypoint(target) ? InfoPoints.waypointChain(target) : null;
        String wpDim = target.dim;
        CrowdData.EMITTERS.remove(target);
        if (wpChain != null) SpawnPoints.reindexChain(wpOwner, wpDim, wpChain);
        CrowdPresence.markInteractiveEdit();
        CrowdData.save();
        WorldSystem.invalidate();
        ToolSounds.deleted();
        ToolHud.notify(Texts.tr("planner.deleted"));
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }

    protected void resetDefaults() {
        CrowdData.Emitter cur = this.point();
        CrowdData.Emitter wpOwner = cur != null && InfoPoints.isWaypoint(cur) ? SpawnPoints.chainOwner(cur) : null;
        String wpChain = cur != null && InfoPoints.isWaypoint(cur) ? InfoPoints.waypointChain(cur) : null;
        String wpDim = cur == null ? null : cur.dim;
        this.save((var0) -> {
            var0.pointType = null;
            var0.pointWeight = null;
            var0.pointRadius = null;
            var0.pointStay = null;
            var0.pointYaw = null;
            var0.spawnTarget = null;
            var0.spawnCount = null;
            var0.spawnMode = null;
            var0.waypointChain = null;
            var0.waypointOrder = null;
            var0.waypointClosed = null;
        });
        if (wpChain != null && wpDim != null) {
            SpawnPoints.reindexChain(wpOwner, wpDim, wpChain);
            CrowdData.save();
        }
        this.rebuildLayout();
    }

    protected void buildWidgets() {
        this.choosing = false;
        this.menuScroll = 0;
        CrowdData.Emitter var1 = this.point();
        this.layoutType = var1 == null ? Type.INTEREST : InfoPoints.type(var1);
        UiRect var2 = this.bodyRect;
        if (var2.h() >= 88) {
            this.warnRect = var2.bottomSlice(11);
            this.formCard = var2.trimBottom(11, UiMetrics.GAP_TIGHT);
        } else {
            this.warnRect = UiRect.EMPTY;
            this.formCard = var2;
        }

        int var3 = this.layoutType == Type.SPAWN ? 6 : 4;
        UiRect var4 = this.formCard.inset(UiMetrics.PAD_COMPACT);
        int var5 = var4.h() >= var3 * 18 ? UiMetrics.GAP_TIGHT : 2;
        this.rows = var4.rows(var3, var5);
        this.fieldWidth = Math.min(126, Math.max(60, var4.w() / 2));
        this.type = this.addRowButton(this.rows[0], this::toggleTypeMenu);
        if (this.layoutType == Type.SPAWN) {
            this.yawVal = this.addRowValue(this.rows[1], 0, 355, 15, () -> this.displayed == null ? 0.0D : InfoPoints.yawDegrees(this.displayed), (v) -> this.save((em) -> em.pointYaw = (v % 360.0D + 360.0D) % 360.0D), Texts.tr("point.spawn_yaw_tip"));
            this.targetBtn = this.addRowButton(this.rows[2], this::toggleTargetMenu);
            this.spawnCountVal = this.addRowValue(this.rows[3], 1, 64, 1, () -> this.displayed == null ? 1.0D : (double)InfoPoints.spawnCount(this.displayed), (v) -> this.save((em) -> em.spawnCount = Math.max(1, (int)Math.round(v))), Texts.tr("point.spawn_count_tip"));
            this.spawnModeBtn = this.addRowButton(this.rows[4], this::toggleSpawnModeMenu);
            this.routeBtn = this.addRowButton(this.rows[5], this::toggleRouteMenu);
        } else if (this.layoutType == Type.WAYPOINT) {
            this.routeBtn = this.addRowButton(this.rows[1], this::toggleRouteMenu);
            this.waypointOrderVal = this.addRowValue(this.rows[2], 1, 512, 1, () -> this.displayed == null ? 1.0D : (double)Math.max(1, InfoPoints.waypointOrder(this.displayed)), (v) -> this.save((em) -> em.waypointOrder = Math.max(1, (int)Math.round(v))), Texts.tr("point.waypoint_order_tip"));
            this.loopBtn = this.addRowButton(this.rows[3], this::toggleLoop).tip(Texts.tr("point.waypoint_loop_tip"));
        } else {
            this.weight = this.addRowValue(this.rows[1], 0, 100, 5, () -> this.displayed == null ? 0.0D : InfoPoints.weight(this.displayed) * 100.0D, (v) -> this.save((em) -> em.pointWeight = v / 100.0D), Texts.tr("point.weight_tip"));
            this.radius = this.addRowValue(this.rows[2], 1, 64, 1, () -> this.displayed == null ? 1.0D : InfoPoints.radius(this.displayed), (v) -> this.save((em) -> em.pointRadius = v), Texts.tr("point.radius_tip"));
            this.duration = this.addRowButton(this.rows[3], () -> this.choose(this.duration, this.durationIndex()));
        }

        this.sync();
    }

    private UiButton addRowButton(UiRect var1, UiButton.Press var2) {
        int var3 = Math.min(16, Math.max(12, var1.h()));
        int var4 = var1.y() + (var1.h() - var3) / 2;
        return (UiButton)this.addRenderableWidget(new UiButton(var1.right() - this.fieldWidth, var4, this.fieldWidth, var3, "", -1, UiButton.Style.BUTTON, var2));
    }

    private UiValue addRowValue(UiRect var1, int var2, int var3, int var4, DoubleSupplier var5, DoubleConsumer var6, String var7) {
        int var8 = Math.min(16, Math.max(12, var1.h()));
        int var9 = var1.y() + (var1.h() - var8) / 2;
        return (UiValue)this.addRenderableWidget((new UiValue(var1.right() - this.fieldWidth, var9, this.fieldWidth, var8, (double)var2, (double)var3, (double)var4, var5, var6, 0, this.fieldWidth < 68)).tip(var7));
    }

    private void rebuildLayout() {
        if (this.minecraft != null) {
            this.init(this.minecraft, this.width, this.height);
        }

    }

    private void toggleTypeMenu() {
        if (this.displayed != null) {
            this.choose(this.type, InfoPoints.type(this.displayed).ordinal());
        }
    }

    private void toggleTargetMenu() {
        if (this.displayed != null && !this.cachedTargets.isEmpty()) {
            String var1 = JurisdictionZones.isDistrictArmedSpawn(this.displayed) ? this.displayed.spawnTarget : SpawnPoints.resolveTargetKey(PointCoverage.owner(this.displayed), this.displayed.spawnTarget);
            int var2 = 0;

            for(int var3 = 0; var3 < this.cachedTargets.size(); ++var3) {
                if (((SpawnPoints.TargetOption)this.cachedTargets.get(var3)).key().equals(var1)) {
                    var2 = var3;
                    break;
                }
            }

            this.choose(this.targetBtn, var2);
        }
    }

    private void toggleSpawnModeMenu() {
        if (this.displayed != null) {
            this.choose(this.spawnModeBtn, InfoPoints.spawnMode(this.displayed).ordinal());
        }
    }

    private void toggleRouteMenu() {
        if (this.displayed != null) {
            if (this.layoutType == Type.SPAWN || !this.cachedChains.isEmpty()) {
                String var1 = InfoPoints.waypointChain(this.displayed);
                int var2 = 0;
                if (this.layoutType == Type.SPAWN) {
                    if (InfoPoints.spawnMode(this.displayed) == SpawnMode.ROUTE && var1 != null) {
                        int var3 = this.cachedChains.indexOf(var1);
                        if (var3 >= 0) {
                            var2 = var3 + 1;
                        }
                    }
                } else {
                    var2 = var1 == null ? 0 : Math.max(0, this.cachedChains.indexOf(var1));
                }

                this.choose(this.routeBtn, var2);
            }
        }
    }

    private void toggleLoop() {
        if (this.displayed != null && ClientCrowdStore.planningReady()) {
            String var1 = InfoPoints.waypointChain(this.displayed);
            CrowdData.Emitter var2 = SpawnPoints.chainOwner(this.displayed);
            boolean var3 = !SpawnPoints.isClosedChain(var2, this.displayed.dim, var1);
            SpawnPoints.setChainClosed(var2, this.displayed.dim, var1, var3);
            CrowdData.save();
        }
    }

    private void choose(UiButton var1, int var2) {
        this.choosing = !this.choosing || this.menuSource != var1;
        this.menuSource = var1;
        this.activeOption = Math.max(0, Math.min(var2, Math.max(0, this.optionCount() - 1)));
        this.menuScroll = Math.max(0, Math.min(this.activeOption - 8 + 1, Math.max(0, this.optionCount() - 8)));
    }

    private int durationIndex() {
        if (this.displayed != null) {
            for(int var1 = 0; var1 < InfoPoints.STAY_SECONDS.length; ++var1) {
                if (InfoPoints.STAY_SECONDS[var1] == InfoPoints.stay(this.displayed)) {
                    return var1;
                }
            }
        }

        return 0;
    }

    private static String durationLabel(int var0) {
        return var0 == 0 ? Texts.tr("point.long_stay") : Texts.tr("point.seconds", new Object[]{var0});
    }

    private int optionCount() {
        if (this.menuSource == this.duration) {
            return InfoPoints.STAY_SECONDS.length;
        } else if (this.menuSource == this.targetBtn) {
            return this.cachedTargets.size();
        } else if (this.menuSource == this.spawnModeBtn) {
            return SPAWN_MODES.length;
        } else if (this.menuSource == this.routeBtn) {
            return this.layoutType == Type.SPAWN ? this.cachedChains.size() + 1 : this.cachedChains.size();
        } else {
            return TYPES.length;
        }
    }

    private int visibleOptions() {
        return Math.min(8, this.optionCount());
    }

    private UiRect dropdownRect() {
        UiRect var1 = UiRect.of(this.menuSource.getX(), this.menuSource.getY(), this.menuSource.getWidth(), this.menuSource.getHeight());
        return UiRect.placeDropdown(var1, var1.w(), this.visibleOptions() * 16, 2, this.safeViewport());
    }

    private void selectOption(int var1) {
        this.choosing = false;
        if (this.menuSource == this.duration) {
            this.save((var1x) -> var1x.pointStay = InfoPoints.STAY_SECONDS[var1]);
        } else if (this.menuSource == this.targetBtn) {
            if (var1 >= 0 && var1 < this.cachedTargets.size()) {
                String var2 = ((SpawnPoints.TargetOption)this.cachedTargets.get(var1)).key();
                this.save((var1x) -> {
                    var1x.spawnTarget = "free_default".equals(var2) ? null : var2;
                    if (var2 != null && var2.startsWith("district_team:")) {
                        var1x.appearance = "entity";
                    }

                });
            }
        } else if (this.menuSource == this.spawnModeBtn) {
            InfoPoints.SpawnMode var3 = SPAWN_MODES[var1];
            this.save((var1x) -> {
                var1x.spawnMode = var3.key();
                if (var3 == SpawnMode.ROUTE && InfoPoints.waypointChain(var1x) == null) {
                    CrowdData.Emitter var2 = PointCoverage.owner(var1x);
                    CrowdData.Emitter chOwner = var2 != null ? var2 : SpawnPoints.chainOwner(var1x);
                    List<String> var4 = SpawnPoints.availableChains(chOwner, var1x.dim);
                    if (!var4.isEmpty()) {
                        var1x.waypointChain = (String)Compat1201.first(var4);
                    }
                }

            });
        } else if (this.menuSource == this.routeBtn) {
            if (this.layoutType == Type.SPAWN) {
                if (var1 == 0) {
                    this.save((var0) -> {
                        var0.waypointChain = null;
                        if (InfoPoints.spawnMode(var0) == SpawnMode.ROUTE) {
                            var0.spawnMode = SpawnMode.STANDARD.key();
                        }

                    });
                } else if (var1 - 1 < this.cachedChains.size()) {
                    String var4 = (String)this.cachedChains.get(var1 - 1);
                    this.save((var1x) -> {
                        var1x.waypointChain = var4;
                        var1x.spawnMode = SpawnMode.ROUTE.key();
                    });
                }
            } else if (var1 >= 0 && var1 < this.cachedChains.size()) {
                String var5 = (String)this.cachedChains.get(var1);
                this.save((var1x) -> var1x.waypointChain = var5);
            }
        } else {
            InfoPoints.Type var6 = TYPES[var1];
            this.save((var1x) -> {
                var1x.pointType = var6.key();
                if (var6 == Type.SPAWN) {
                    if (var1x.spawnMode == null) {
                        var1x.spawnMode = SpawnMode.STANDARD.key();
                    }

                    if (var1x.spawnCount == null) {
                        var1x.spawnCount = 1;
                    }

                    if (var1x.pointYaw == null) {
                        var1x.pointYaw = 0.0D;
                    }
                } else if (var6 == Type.WAYPOINT) {
                    CrowdData.Emitter var2 = SpawnPoints.chainOwner(var1x);
                    if (!InfoPoints.validChain(var1x.waypointChain)) {
                        String var3 = SpawnPoints.nextFreeChain(var2, var1x.dim);
                        var1x.waypointChain = var3 != null ? var3 : "A";
                    }

                    if (var1x.waypointOrder == null || var1x.waypointOrder < 1) {
                        var1x.waypointOrder = SpawnPoints.nextOrder(var2, var1x.dim, var1x.waypointChain);
                    }
                }

            });
            this.rebuildLayout();
        }

    }

    private void sync() {
        CrowdData.Emitter next = this.point();
        if (next != this.displayed) {
            this.cancelFocusedValue();
            this.choosing = false;
        }
        this.displayed = next;
        InfoPoints.Type selected = next == null ? Type.INTEREST : InfoPoints.type(next);
        if (next != null && selected != this.layoutType) {
            this.rebuildLayout();
            return;
        }
        boolean ready = next != null && ClientCrowdStore.planningReady();
        String reason = Texts.tr("planner.syncing");
        this.type.setMessage(Component.literal(Texts.tr("point." + selected.key()) + "  ▾"));
        this.type.accent(selected.color);
        this.type.tip(Texts.tr("point." + selected.key() + "_tip"));
        this.type.lock(!ready, reason);
        if (!ready) this.choosing = false;

        if (this.layoutType == Type.SPAWN) {
            CrowdData.Emitter owner = next == null ? null : PointCoverage.owner(next);
            CrowdData.Emitter chainOwner = owner != null || next == null ? owner : SpawnPoints.chainOwner(next);
            CrowdData.Emitter inDistrict = next == null || next.a == null ? null
                    : JurisdictionZones.findAt(CrowdData.EMITTERS, next.dim, next.a[0], next.a[2]);
            var mergedTargets = new ArrayList<SpawnPoints.TargetOption>();
            if (owner != null) {
                mergedTargets.addAll(SpawnPoints.targetOptions(owner));
            } else if (inDistrict != null) {
                mergedTargets.add(new SpawnPoints.TargetOption("free_default", Texts.tr("point.free_spawn_target"), 1, false));
            }
            if (inDistrict != null) {
                mergedTargets.addAll(SpawnPoints.districtTargetOptions(inDistrict));
            }
            this.cachedTargets = List.copyOf(mergedTargets);
            List<String> chains = next == null ? List.of() : SpawnPoints.availableChains(chainOwner, next.dim);
            if (inDistrict != null && next != null) {
                var allChains = new LinkedHashSet<String>(chains);
                allChains.addAll(SpawnPoints.districtChains(inDistrict, next.dim));
                var sorted = new ArrayList<>(allChains);
                sorted.sort(String::compareTo);
                this.cachedChains = List.copyOf(sorted);
            } else {
                this.cachedChains = chains;
            }
            this.yawVal.lock(!ready, reason);
            this.spawnCountVal.lock(!ready, reason);

            CrowdData.Emitter armedDistrict = next == null ? null : PointCoverage.armedSpawnDistrict(next);
            CrowdData.Emitter freeDistrict = owner == null && armedDistrict == null && next != null ? PointCoverage.freeSpawnDistrict(next) : null;
            String targetLabel = armedDistrict != null ? Texts.tr("point.district_armed_badge")
                    : freeDistrict != null ? Texts.tr("point.free_spawn_target") : Texts.tr("point.spawn_no_area");
            if (!this.cachedTargets.isEmpty() && next != null) {
                String resolved = JurisdictionZones.isDistrictArmedSpawn(next)
                        ? next.spawnTarget
                        : (owner != null ? SpawnPoints.resolveTargetKey(owner, next.spawnTarget) : "free_default");
                targetLabel = Compat1201.first(this.cachedTargets).label();
                for (var opt : this.cachedTargets) {
                    if (opt.key().equals(resolved)) { targetLabel = opt.label(); break; }
                }
            }
            this.targetBtn.setMessage(Component.literal(UiKit.ellipsis(this.font, targetLabel, this.targetBtn.getWidth() - 18) + "  ▾"));
            this.targetBtn.lock(!ready || this.cachedTargets.isEmpty(), !ready ? reason : Texts.tr("point.unreachable"));

            InfoPoints.SpawnMode mode = next == null ? SpawnMode.STANDARD : InfoPoints.spawnMode(next);
            this.spawnModeBtn.setMessage(Component.literal(Texts.tr("point.spawn_mode_" + mode.key()) + "  ▾"));
            this.spawnModeBtn.lock(!ready, reason);

            this.routeBtn.visible = true;
            String chain = next == null ? null : InfoPoints.waypointChain(next);
            String routeLabel = this.cachedChains.isEmpty() ? Texts.tr("point.no_routes")
                    : mode == SpawnMode.ROUTE && chain != null && this.cachedChains.contains(chain) ? chain
                    : Texts.tr("point.route_none");
            this.routeBtn.setMessage(Component.literal(routeLabel + "  ▾"));
            this.routeBtn.lock(!ready || this.cachedChains.isEmpty(), !ready ? reason : Texts.tr("point.no_routes"));
        } else if (this.layoutType == Type.WAYPOINT) {
            var letters = new ArrayList<String>(26);
            for (char c = 'A'; c <= 'Z'; c++) letters.add(String.valueOf(c));
            this.cachedChains = letters;
            String chain = next == null ? "A" : InfoPoints.waypointChain(next);
            this.routeBtn.setMessage(Component.literal(Texts.tr("point.route_name", chain == null ? "A" : chain) + "  ▾"));
            this.routeBtn.lock(!ready, reason);
            this.waypointOrderVal.lock(!ready, reason);
            CrowdData.Emitter owner = next == null ? null : SpawnPoints.chainOwner(next);
            int chainSize = next == null || chain == null ? 0 : SpawnPoints.waypoints(owner, next.dim, chain).size();
            boolean closed = chain != null && SpawnPoints.isClosedChain(owner, next.dim, chain);
            this.loopBtn.setSelected(closed);
            this.loopBtn.setMessage(Component.literal(Texts.tr(closed ? "point.waypoint_loop_on" : "point.waypoint_loop_off")));
            this.loopBtn.lock(!ready || chainSize < 3, !ready ? reason : Texts.tr("point.waypoint_loop_need"));
        } else {
            this.weight.lock(!ready, reason);
            this.radius.lock(!ready, reason);
            this.duration.visible = selected == Type.INTEREST;
            this.duration.setMessage(Component.literal(durationLabel(InfoPoints.STAY_SECONDS[this.durationIndex()]) + "  ▾"));
            this.duration.lock(!ready, reason);
            if (this.menuSource == this.duration && !this.duration.visible) this.choosing = false;
        }
        if (this.choosing) {
            int opts = this.optionCount();
            if (opts <= 0) {
                this.choosing = false;
                this.menuScroll = 0;
            } else {
                this.activeOption = Compat1201.clamp(this.activeOption, 0, opts - 1);
                this.menuScroll = Compat1201.clamp(this.menuScroll, 0, Math.max(0, opts - 8));
            }
        }
    }

    protected void drawContent(GuiGraphics var1, int var2, int var3, float var4) {
        this.sync();
        UiKit.sectionCard(var1, this.formCard, this.accent);
        this.label(var1, this.rows[0], "point.type", 16);
        if (this.layoutType == Type.SPAWN) {
            this.label(var1, this.rows[1], "point.spawn_yaw", 48);
            this.label(var1, this.rows[2], "point.spawn_target", 24);
            this.label(var1, this.rows[3], "point.spawn_count", 9);
            this.label(var1, this.rows[4], "point.spawn_mode", 3);
            if (this.routeBtn.visible) {
                this.label(var1, this.rows[5], "point.spawn_route", 1);
            }
        } else if (this.layoutType == Type.WAYPOINT) {
            this.label(var1, this.rows[1], "point.waypoint_chain", 1);
            this.label(var1, this.rows[2], "point.waypoint_order", 49);
            this.label(var1, this.rows[3], "point.waypoint_loop", 17);
        } else {
            this.label(var1, this.rows[1], "point.weight", 9);
            this.label(var1, this.rows[2], "point.radius", 26);
            if (this.duration.visible) {
                this.label(var1, this.rows[3], "point.duration", 14);
            }
        }

        if (this.displayed != null && !this.warnRect.isEmpty()) {
            if (PointCoverage.armedSpawnDistrict(this.displayed) != null) {
                UiKit.text(var1, UiKit.ellipsis(this.font, Texts.tr("point.district_armed_badge"), this.warnRect.w()), this.warnRect.x(), this.warnRect.y() + 2, 16498468);
            } else if (PointCoverage.freeSpawnDistrict(this.displayed) != null) {
                UiKit.text(var1, UiKit.ellipsis(this.font, Texts.tr("jurisdiction.free_spawn_badge"), this.warnRect.w()), this.warnRect.x(), this.warnRect.y() + 2, 12616956);
            } else if (!PointCoverage.reachable(this.displayed)) {
                UiKit.text(var1, UiKit.ellipsis(this.font, Texts.tr("point.unreachable"), this.warnRect.w()), this.warnRect.x(), this.warnRect.y() + 2, 16742268);
            }
        }

    }

    protected void drawOverlay(GuiGraphics var1, int var2, int var3) {
        if (this.choosing && this.optionCount() != 0) {
            var1.flush();
            UiRect var4 = this.dropdownRect();
            int var5 = var4.x();
            int var6 = var4.y();
            int var7 = var4.w();
            int var8 = this.visibleOptions();
            var1.pose().pushPose();

            try {
                var1.pose().translate(0.0F, 0.0F, 400.0F);
                var1.fill(var5 - 1, var6 - 1, var5 + var7 + 1, var6 + var4.h() + 1, -15460062);
                UiKit.fillA(var1, var5, var6 - 1, var7, 1, UiTheme.copper, 160);

                for(int var9 = 0; var9 < var8; ++var9) {
                    int var10 = this.menuScroll + var9;
                    int var11 = var6 + var9 * 16;
                    boolean var12 = var2 >= var5 && var2 < var5 + var7 && var3 >= var11 && var3 < var11 + 16;
                    var1.fill(var5, var11, var5 + var7, var11 + 16, UiStyle.orbit() ? (!var12 && var10 != this.activeOption ? -16777216 | UiTheme.card : -5847862) : (!var12 && var10 != this.activeOption ? -14077379 : -11508879));
                    int var13 = this.optionColor(var10);
                    String var14 = this.optionLabel(var10);
                    PanelSkin.pointSample(var1, var5 + 4, var11 + 5, var5 + 9, var11 + 10, -16777216 | var13, this.menuSource, this.type);
                    UiKit.text(var1, UiKit.ellipsis(this.font, var14, Math.max(0, var7 - 19)), var5 + 15, var11 + 4, UiTheme.text);
                }

                var1.flush();
            } finally {
                var1.pose().popPose();
            }

        }
    }

    private int optionColor(int var1) {
        if (this.menuSource == this.type) {
            return TYPES[var1].color;
        } else if (this.menuSource == this.targetBtn && var1 < this.cachedTargets.size()) {
            return ((SpawnPoints.TargetOption)this.cachedTargets.get(var1)).team() ? 14728297 : this.accent;
        } else {
            return this.menuSource == this.routeBtn ? 15922424 : this.accent;
        }
    }

    private String optionLabel(int var1) {
        if (this.menuSource == this.duration) {
            return durationLabel(InfoPoints.STAY_SECONDS[var1]);
        } else if (this.menuSource == this.targetBtn) {
            return ((SpawnPoints.TargetOption)this.cachedTargets.get(var1)).label();
        } else if (this.menuSource == this.spawnModeBtn) {
            return Texts.tr("point.spawn_mode_" + SPAWN_MODES[var1].key());
        } else if (this.menuSource == this.routeBtn) {
            if (this.layoutType == Type.SPAWN) {
                return var1 == 0 ? Texts.tr("point.route_none") : (String)this.cachedChains.get(var1 - 1);
            } else {
                return Texts.tr("point.route_name", new Object[]{this.cachedChains.get(var1)});
            }
        } else {
            return Texts.tr("point." + TYPES[var1].key());
        }
    }

    protected void drawTooltips(GuiGraphics var1, int var2, int var3) {
        if (!this.choosing) {
            super.drawTooltips(var1, var2, var3);
        }

    }

    public boolean mouseClicked(double var1, double var3, int var5) {
        if (!this.choosing) {
            return super.mouseClicked(var1, var3, var5);
        } else {
            UiRect var6 = this.dropdownRect();
            if (var5 == 0 && var6.contains(var1, var3)) {
                this.selectOption(this.menuScroll + (int)((var3 - (double)var6.y()) / 16.0D));
            } else {
                this.choosing = false;
            }

            return true;
        }
    }

    public boolean mouseScrolled(double var1, double var3, double var7) {
        if (this.choosing && this.optionCount() > 8 && var7 != 0.0D) {
            this.menuScroll = Compat1201.clamp((long)(this.menuScroll + (var7 > 0.0D ? -1 : 1)), 0, this.optionCount() - 8);
            return true;
        } else {
            return super.mouseScrolled(var1, var3, var7);
        }
    }

    public boolean keyPressed(int var1, int var2, int var3) {
        if (!this.choosing) {
            if (var1 == GLFW.GLFW_KEY_DELETE && !(this.getFocused() instanceof UiValue v && v.editing())) {
                this.deleteCurrentPoint();
                return true;
            }
            return super.keyPressed(var1, var2, var3);
        } else {
            int var4 = this.optionCount();
            if (var4 == 0) {
                this.choosing = false;
                return true;
            } else {
                switch (var1) {
                    case 256:
                        this.choosing = false;
                        break;
                    case 257:
                    case 335:
                        this.selectOption(this.activeOption);
                        break;
                    case 264:
                        this.activeOption = (this.activeOption + 1) % var4;
                        break;
                    case 265:
                        this.activeOption = Math.floorMod(this.activeOption - 1, var4);
                        break;
                    default:
                        return false;
                }

                if (this.activeOption < this.menuScroll) {
                    this.menuScroll = this.activeOption;
                } else if (this.activeOption >= this.menuScroll + 8) {
                    this.menuScroll = this.activeOption - 8 + 1;
                }

                return true;
            }
        }
    }

    private void label(GuiGraphics var1, UiRect var2, String var3, int var4) {
        UiKit.labeledRow(var1, this.font, var2, this.fieldWidth, 4, var4, Texts.tr(var3), this.accent, UiTheme.muted);
    }
}
