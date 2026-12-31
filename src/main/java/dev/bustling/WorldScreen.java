package dev.bustling;

import com.mojang.brigadier.tree.CommandNode;
import dev.bustling.LayoutPayloads.CrowdComputeSync;
import dev.bustling.LayoutPayloads.ServerComputeState;
import dev.bustling.TwoStepConfirmScreen.Mode;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

public final class WorldScreen extends UiScreen {
    private static final int W = 336;
    private static final int H = 216;
    private static final SystemToast.SystemToastIds VIEW_ACTIVITY_NOTICE = SystemToast.SystemToastIds.NARRATOR_TOGGLE;
    private static final ResourceLocation TEX_HARDWARE = Compat1201.rl("bustling", "textures/gui/world_hardware.png");
    private static int lastTab;
    private int page;
    private final Screen parent;
    private UiButton coreTab;
    private UiButton visualsTab;
    private UiButton detailButton;
    private final ModSupportTab support;
    private UiButton systemButton;
    private UiButton shadowButton;
    private UiButton dynamicLightButton;
    private UiButton activityButton;
    private UiButton originalButton;
    private UiButton avoidButton;
    private UiButton pushButton;
    private UiButton environmentButton;
    private UiButton environmentConfigButton;
    private UiButton footstepsButton;
    private UiButton equipmentButton;
    private UiButton ragdollButton;
    private UiButton serverComputeButton;
    private UiValue radiusValue;
    private UiValue visibleRadiusValue;
    private UiValue totalValue;
    private UiValue standingValue;
    private UiValue budgetValue;
    private UiValue pushRadiusValue;
    private UiRect leftCard;
    private UiRect rightCard;
    private UiRect[] leftRows;
    private UiRect[] rightRows;
    private UiRect footerRule;
    private UiRect presetBand;
    private UiRect statusBand;
    private int fieldWidth;
    private int compactFieldWidth;
    private int rowHeight;
    private int presetNameX;
    private int plannerLeftX;
    private boolean showFooter;
    private static final int LEVER_SPACE = 52;
    private float leverDegrees;
    private long lastOverlayMs;
    private final float[] gearAngles;

    public WorldScreen() {
        this((Screen)null);
    }

    public WorldScreen(Screen var1) {
        super(Texts.tr("common.settings"));
        this.page = lastTab;
        this.support = new ModSupportTab();
        this.leftCard = UiRect.EMPTY;
        this.rightCard = UiRect.EMPTY;
        this.leftRows = new UiRect[0];
        this.rightRows = new UiRect[0];
        this.footerRule = UiRect.EMPTY;
        this.presetBand = UiRect.EMPTY;
        this.statusBand = UiRect.EMPTY;
        this.leverDegrees = targetLeverDegrees();
        this.gearAngles = new float[]{((float)Math.PI / 8F), 0.0F, ((float)Math.PI / 8F)};
        this.parent = var1;
    }

    public static void open() {
        Minecraft var0 = Minecraft.getInstance();
        WorldSystem.load();
        var0.setScreen(new WorldScreen(var0.screen));
    }

    protected int nominalWidth() {
        return 336;
    }

    protected int nominalHeight() {
        return 216;
    }

    protected int accentColor() {
        return 8828630;
    }

    protected int titleIcon() {
        return 30;
    }

    protected String titleText() {
        return Texts.tr("common.settings");
    }

    protected Screen parentScreen() {
        return this.parent;
    }

    protected int outerMarginLeft() {
        return WheelSet.leftClearance(this.width);
    }

    protected int outerMarginRight() {
        return WheelSet.rightClearance(this.width);
    }

    protected void resetDefaults() {
        WorldSystem.resetDefaults();
        this.syncLocks();
    }

    protected String resetTip() {
        return Texts.tr("world.reset");
    }

    protected boolean canReset() {
        return WorldSystem.performancePreset() == null;
    }

    protected String resetLockReason() {
        return Texts.tr("world.preset_lock");
    }

    protected int addHeaderTools(int var1) {
        this.addHeaderButton(var1, 43, Texts.tr("filter.title"), () -> this.minecraft.setScreen(new LayoutFilterScreen(this)));
        var1 -= 18;
        this.addHeaderButton(var1, 44, Texts.tr("world.behavior"), () -> this.minecraft.setScreen(new CrowdBehaviorScreen(this)));
        var1 -= 18;
        this.addHeaderButton(var1, 79, Texts.tr("sound_hub.title"), () -> SoundFieldHubScreen.open(this));
        return var1 - 14 - 4;
    }

    public boolean mouseScrolled(double var1, double var3, double var7) {
        return this.page == 2 && this.support.mouseScrolled(var1, var3, 0.0D, var7) ? true : super.mouseScrolled(var1, var3, var7);
    }

    public boolean mouseClicked(double var1, double var3, int var5) {
        if (var5 == 0) {
            int var6 = this.hitLeftGear(var1, var3);
            if (var6 == 0) {
                this.switchPage(0);
                ToolSounds.gear();
                return true;
            }

            if (var6 == 1) {
                this.switchPage(1);
                ToolSounds.gear();
                return true;
            }

            if (var6 == 2) {
                tag.tug();
                this.switchPage(this.page == 2 ? lastTab : 2);
                ToolSounds.gear();
                return true;
            }

            if (this.overRightLever(var1, var3)) {
                this.cancelFocusedValue();
                WorldSystem.setEnabled(!WorldSystem.enabled);
                this.syncLocks();
                ToolSounds.gear();
                return true;
            }
        }

        if (var5 == 1 && this.overRightLever(var1, var3)) {
            this.cancelFocusedValue();
            ModPerfHud.toggle();
            ToolSounds.gear();
            return true;
        } else {
            return this.page == 2 && this.support.mouseClicked(var1, var3, var5) ? true : super.mouseClicked(var1, var3, var5);
        }
    }

    private int leftGearEdgeX() {
        return WheelSet.axleX(this.left);
    }

    private int leftGearY(int var1) {
        return WheelSet.centreY(this.left, this.top, var1);
    }

    private int leftGearSize(int var1) {
        return WheelSet.diameter(this.left, var1);
    }

    private int hitLeftGear(double var1, double var3) {
        return WheelSet.hitWheel(var1, var3, this.left, this.top, this.gearAngles);
    }

    private static float targetLeverDegrees() {
        return ModPerfHud.isVisible() ? 45.0F : (WorldSystem.enabled ? 15.0F : 0.0F);
    }

    private int rightLeverEdgeX() {
        return this.left + this.panelW - 1;
    }

    private float leverScale() {
        return Math.min(1.0F, ((float)(this.width - this.rightLeverEdgeX()) - 4.0F) / 48.0F);
    }

    private int rightLeverPivotY() {
        return this.top + 56;
    }

    private boolean overRightLever(double var1, double var3) {
        return WheelSet.hitArm(var1, var3, this.rightLeverEdgeX(), this.rightLeverPivotY(), this.width, this.height, this.leverDegrees);
    }

    protected void buildWidgets() {
        boolean var1 = this.panelW < 280;
        UiRect var2 = this.bodyRect;
        boolean var3 = var2.h() < 136;
        int var4 = var3 ? 14 : UiMetrics.TAB_H;
        UiRect var5 = var2.topSlice(var4);
        var2 = var2.trimTop(var4, var3 ? 3 : UiMetrics.GAP_TIGHT);
        UiRect[] var6 = var5.columns(2, 4);
        this.coreTab = (UiButton)this.addRenderableWidget((new UiButton(var6[0].x(), var6[0].y(), var6[0].w(), var6[0].h(), Texts.tr("world.tab_core"), 33, UiButton.Style.TAB, () -> this.switchPage(0))).accent(this.accent).tip(Texts.tr("world.tab_core_tip")));
        this.visualsTab = (UiButton)this.addRenderableWidget((new UiButton(var6[1].x(), var6[1].y(), var6[1].w(), var6[1].h(), Texts.tr("world.tab_visuals"), 44, UiButton.Style.TAB, () -> this.switchPage(1))).accent(this.accent).tip(Texts.tr("world.tab_visuals_tip")));
        this.detailButton = null;
        this.showFooter = var2.h() >= 116;
        if (this.showFooter) {
            UiRect var7 = var2.bottomSlice(30);
            var2 = var2.trimBottom(30, UiMetrics.GAP_TIGHT);
            this.footerRule = var2.bottomSlice(2);
            var2 = var2.trimBottom(2, UiMetrics.GAP_TIGHT);
            int var8 = Math.min(28, Math.max(22, var7.h() - 2));
            UiRect var9 = var7.rightSlice(var8).center(var8, var8);
            this.plannerLeftX = var9.x();
            this.addRenderableWidget(new PlannerEntryButton(var9.x(), var9.y(), var8, () -> MapPlannerScreen.open(this)));
            UiRect var10 = var7.trimRight(var8, 6);
            this.presetBand = var10.topSlice(15);
            this.statusBand = var10.bottomSlice(11);
            byte var11 = 14;
            int var12 = this.minecraft.font.width(Texts.tr("world.presets"));
            int var13 = this.presetBand.x() + var12 + 7;
            byte var14 = 20;

            for (PerformancePreset var15 : PerformancePreset.values()) {
                this.addRenderableWidget(new PresetButton(var13 + var15.ordinal() * var14, this.presetBand.y(), var11, var15, () -> {
                    WorldSystem.togglePreset(var15);
                    this.syncLocks();
                }));
            }

            // At compact widths the last lamp already has six pixels of trailing space.
            int lampEnd = var13 + PerformancePreset.values().length * var14;
            this.presetNameX = lampEnd + (this.presetBand.right() - lampEnd >= 128 ? 4 : 0);
            // Leave a full preset name plus a gap when the footer is compressed.
            int space = this.presetBand.right() - this.presetNameX;
            int labelWidth = this.minecraft.font.width(Texts.tr("world.preset_custom"));
            int var26 = Math.min(91, Math.min(space, Math.max(57, space - labelWidth - 6)));
            if (var26 >= 46) {
                this.detailButton = this.detail(this.presetBand.right() - var26, this.presetBand.y(), var26, this.presetBand.h());
            }
        } else {
            this.footerRule = UiRect.EMPTY;
            this.presetBand = UiRect.EMPTY;
            this.statusBand = UiRect.EMPTY;
            this.plannerLeftX = var2.right();
        }

        this.support.layout(var2);
        UiRect[] var21 = var2.columns(2, UiMetrics.GAP);
        this.leftCard = var21[0];
        this.rightCard = var21[1];
        UiRect var22 = this.leftCard.inset(UiMetrics.PAD_COMPACT, UiMetrics.GAP_TIGHT);
        UiRect var23 = this.rightCard.inset(UiMetrics.PAD_COMPACT, UiMetrics.GAP_TIGHT);
        int var24 = var22.h() >= 96 ? UiMetrics.GAP_TIGHT : 2;
        this.leftRows = var22.rows(5, var24);
        this.rightRows = var23.rows(5, var24);
        this.rowHeight = Math.min(18, Math.max(12, this.leftRows[0].h()));
        this.fieldWidth = Compat1201.clamp((long)(var22.w() - 56), 48, 72);
        this.compactFieldWidth = Compat1201.clamp((long)(var22.w() - 62), 42, 56);
        // Align the value column on a full-width panel, preserving room for seven digits.
        if (var22.w() >= 130) {
            this.fieldWidth = 68;
            this.compactFieldWidth = 68;
        } else {
            int cpuLabel = this.font.width(Texts.tr("world.cpu_budget"));
            this.compactFieldWidth = Math.max(42, Math.min(this.compactFieldWidth, var22.w() - cpuLabel - 24));
            if (var22.w() >= 105) this.fieldWidth = this.compactFieldWidth;
        }
        this.systemButton = this.row(this.leftRows[0], var1 ? Texts.tr("world.system_short") : Texts.tr("world.system"), 31, () -> WorldSystem.setEnabled(!WorldSystem.enabled), Texts.tr("world.system_tip"));
        this.originalButton = this.row(this.rightRows[0], Texts.tr("world.original"), 9, () -> {
            WorldSystem.useEmitterCounts = !WorldSystem.useEmitterCounts;
            WorldSystem.save();
            this.syncLocks();
        }, Texts.tr("world.original_tip"));
        this.activityButton = this.row(this.leftRows[1], var1 ? Texts.tr("world.active_short") : Texts.tr("world.active"), 33, () -> {
            WorldSystem.activeEnabled = !WorldSystem.activeEnabled;
            WorldSystem.save();
            this.syncLocks();
        }, Texts.tr("world.active_tip"));
        this.radiusValue = this.value(this.rightRows[1], this.compactFieldWidth, 1.0D, 96.0D, 1.0D, () -> (double)WorldSystem.activeRadius, this::setActiveRadius, Texts.tr("world.radius_tip"));
        this.standingValue = this.value(this.leftRows[2], this.compactFieldWidth, 0.0D, 100.0D, 5.0D, () -> ClientBehavior.remote == null ? WorldSystem.effectiveStandingFraction() * 100.0D : (double)ClientBehavior.remote.standingPercent, (var0) -> {
            if (!ClientBehavior.locked()) {
                if (ClientBehavior.remote == null) {
                    WorldSystem.setStandingFraction(var0 / 100.0D);
                } else {
                    ClientBehavior.remote.standingPercent = (int)Math.round(var0);
                    ClientBehavior.save();
                }

            }
        }, Texts.tr("world.idle_tip"));
        this.totalValue = this.value(this.rightRows[2], this.fieldWidth, 0.0D, 1000000.0D, 16.0D, () -> (double)WorldSystem.maxTotal, (var0) -> WorldSystem.setMaxTotal((int)Math.round(var0)), Texts.tr("world.cap_tip"));
        this.budgetValue = this.value(this.leftRows[3], this.compactFieldWidth, 1.0D, 4.0D, 1.0D, () -> (double)WorldSystem.navigationBudget, (var0) -> {
            WorldSystem.navigationBudget = (int)Math.round(var0);
            WorldSystem.save();
        }, Texts.tr("world.cpu_budget_tip"));
        this.visibleRadiusValue = this.value(this.rightRows[3], this.compactFieldWidth, 64.0D, 512.0D, 1.0D, () -> (double)WorldSystem.visibleRadius, (var0) -> {
            WorldSystem.visibleRadius = (int)Math.round(var0);
            WorldSystem.save();
        }, Texts.tr("world.visible_radius_tip"));
        // Merge compact near-range Dynamic Lights toggle cleanly alongside Shadows on leftRows[0]
        UiRect shadowRow = this.leftRows[0];
        int dynW = Compat1201.clamp((long)(shadowRow.w() - 2) / 2 - (this.font.width(Texts.tr("world.shade_compact"))>24 ? 2:0), 42, 68);
        int shadowY = shadowRow.y() + (shadowRow.h() - this.rowHeight) / 2;
        this.shadowButton = (UiButton)this.addRenderableWidget((new UiButton(
                shadowRow.x(), shadowY, Math.max(36, shadowRow.w() - dynW - 2), this.rowHeight,
                Texts.tr(shadowRow.w()<140?"world.shade_compact":"world.shadows_short"), 32,
                UiButton.Style.ROW, false, true, () -> {
                    WorldSystem.shadows = !WorldSystem.shadows;
                    WorldSystem.save();
                })).accent(this.accent).tip(Texts.tr("world.shadows_tip")));
        this.dynamicLightButton = (UiButton)this.addRenderableWidget((new UiButton(
                shadowRow.right() - dynW, shadowY, dynW, this.rowHeight,
                Texts.tr(shadowRow.w()<140?"world.light_compact":"world.dynamic_light_short"), 44,
                UiButton.Style.ROW, false, true, () -> {
                    CrowdDynamicLights.toggle();
                    ToolSounds.gear();
                })).accent(0xF2B84B).tip(Texts.tr("world.dynamic_light_tip")));
        this.equipmentButton = this.row(this.rightRows[0], Texts.tr("equipment.button"), 45, () -> {
            WorldSystem.showEquipment = !WorldSystem.showEquipment;
            WorldSystem.save();
        }, Texts.tr("world.equipment_tip"));
        this.footstepsButton = this.row(this.leftRows[1], var1 ? Texts.tr("world.footsteps_short") : Texts.tr("world.footsteps"), 42, () -> {
            WorldSystem.footsteps = !WorldSystem.footsteps;
            WorldSystem.save();
        }, Texts.tr("world.footsteps_tip"));
        this.avoidButton = this.row(this.rightRows[1], Texts.tr("world.avoid_blocks"), 15, () -> {
            WorldSystem.avoidBlocks = !WorldSystem.avoidBlocks;
            WorldSystem.save();
        }, Texts.tr("world.avoid_blocks_tip"));
        this.pushButton = this.row(this.leftRows[2], Texts.tr("world.avoid_players"), 13, () -> {
            WorldSystem.avoidPlayers = !WorldSystem.avoidPlayers;
            WorldSystem.save();
            this.syncLocks();
        }, Texts.tr("world.avoid_players_tip"));
        this.pushRadiusValue = this.value(this.rightRows[2], this.compactFieldWidth, -30.0D, 30.0D, 1.0D, () -> (double)WorldSystem.playerRadius, (var0) -> {
            WorldSystem.playerRadius = (int)Math.round(var0);
            WorldSystem.save();
        }, Texts.tr("world.push_radius_tip"));
        // F1: Merge environment toggle and environment config gear into a single clean row
        UiRect envRow = this.leftRows[3];
        int envGearW = Math.min(18, Math.max(14, this.rowHeight));
        int envY = envRow.y() + (envRow.h() - this.rowHeight) / 2;
        this.environmentButton = (UiButton)this.addRenderableWidget((new UiButton(envRow.x(), envY, Math.max(24, envRow.w() - envGearW - 2), this.rowHeight, Texts.tr("world.environment"), 39, UiButton.Style.ROW, false, true, ClientBehavior::toggleEnvironment)).accent(this.accent).tip(Texts.tr("world.environment_tip")));
        this.environmentConfigButton = (UiButton)this.addRenderableWidget((new UiButton(envRow.right() - envGearW, envY, envGearW, this.rowHeight, "", 30, UiButton.Style.BUTTON, () -> {
            this.cancelFocusedValue();
            this.minecraft.setScreen(new WorldEnvironmentScreen(this));
        })).accent(this.accent).tip(Texts.tr("world.environment_config_tip")));
        this.ragdollButton = this.row(this.leftRows[4], Texts.tr("world.ragdoll"), 44, this::confirmToggleRagdoll, Texts.tr("world.ragdoll_tip"));
        this.serverComputeButton = this.row(this.rightRows[4], Texts.tr("world.server_compute"), 41, this::confirmToggleServerCompute, Texts.tr("world.server_compute_tip"));
        if (this.detailButton == null) {
            this.detailButton = this.detail(this.leftRows[4].x(), this.leftRows[4].y(), this.leftRows[4].w(), this.rowHeight);
        }

        this.updateTabVisibility();
        this.syncLocks();
    }

    private UiButton detail(int var1, int var2, int var3, int var4) {
        return (UiButton)this.addRenderableWidget((new UiButton(var1, var2, var3, var4, this.detailLabel(), -1, UiButton.Style.BUTTON, () -> {
            byte var10000;
            switch (WorldSystem.detailRange) {
                case 0:
                    var10000 = 32;
                    break;
                case 32:
                    var10000 = 16;
                    break;
                default:
                    var10000 = 0;
            }

            WorldSystem.detailRange = var10000;
            WorldSystem.save();
            this.detailButton.setLabel(this.detailLabel());
        })).accent(this.accent).tip(Texts.tr("world.detail_tip")));
    }

    private String detailLabel() {
        return Texts.tr("world.detail_" + WorldSystem.detailRange);
    }

    private void switchPage(int var1) {
        if (this.page != var1) {
            this.cancelFocusedValue();
            this.setFocused((GuiEventListener)null);
            this.page = var1;
            if (this.page != 2) {
                lastTab = this.page;
            }

            this.updateTabVisibility();
        }
    }

    private void updateTabVisibility() {
        boolean var1 = this.page == 0;
        if (this.coreTab != null) {
            this.coreTab.setSelected(var1);
        }

        if (this.visualsTab != null) {
            this.visualsTab.setSelected(this.page == 1);
        }
        this.detailButton.visible = this.showFooter && this.detailButton.getY() == this.presetBand.y() || var1;
        this.systemButton.visible = var1;
        this.originalButton.visible = var1;
        this.activityButton.visible = var1;
        this.radiusValue.visible = var1;
        this.standingValue.visible = var1;
        this.totalValue.visible = var1;
        this.budgetValue.visible = var1;
        this.visibleRadiusValue.visible = var1;
        this.shadowButton.visible = this.page == 1;
        this.dynamicLightButton.visible = this.page == 1;
        this.equipmentButton.visible = this.page == 1;
        this.footstepsButton.visible = this.page == 1;
        this.avoidButton.visible = this.page == 1;
        this.pushButton.visible = this.page == 1;
        this.pushRadiusValue.visible = this.page == 1;
        this.environmentButton.visible = this.page == 1;
        this.environmentConfigButton.visible = this.page == 1;
        this.ragdollButton.visible = this.page == 1;
        this.serverComputeButton.visible = this.page == 1;
    }

    private void confirmToggleRagdoll() {
        this.cancelFocusedValue();
        if (WorldSystem.ragdollCombat) {
            WorldSystem.setRagdollCombat(false);
            this.syncLocks();
        } else {
            boolean var1 = WorldSystem.localWorld;
            TwoStepConfirmScreen.Mode var2 = var1 ? Mode.LOCAL_RAGDOLL : Mode.RAGDOLL;
            this.minecraft.setScreen(new TwoStepConfirmScreen(this, var2, () -> {
                if (WorldSystem.localWorld == var1) {
                    WorldSystem.setRagdollCombat(true);
                }

                this.syncLocks();
            }));
        }
    }

    private String syncLockReason() {
        if (WorldSystem.localWorld) {
            return Texts.tr("world.server_compute_local");
        } else {
            ClientPacketListener var1 = this.minecraft.getConnection();
            if (var1 != null && ForgePackets.hasClientChannel(ServerComputeState.TYPE) && ForgePackets.hasClientChannel(CrowdComputeSync.TYPE)) {
                CommandNode var2 = var1.getCommands().getRoot().getChild("bustling");
                return var2 != null && var2.getChild("servercompute") != null ? null : Texts.tr("world.sync_permission");
            } else {
                return Texts.tr("world.sync_unavailable");
            }
        }
    }

    private void confirmToggleServerCompute() {
        if (this.syncLockReason() == null) {
            this.cancelFocusedValue();
            if (WorldSystem.serverComputeActive) {
                if (this.minecraft.player != null && this.minecraft.player.connection != null) {
                    this.minecraft.player.connection.sendCommand("bustling servercompute off");
                }

            } else {
                this.minecraft.setScreen(new TwoStepConfirmScreen(this, Mode.SERVER_COMPUTE, () -> {
                    if (!WorldSystem.serverComputeActive && this.syncLockReason() == null && this.minecraft.player != null) {
                        this.minecraft.player.connection.sendCommand("bustling servercompute on");
                    }

                }));
            }
        }
    }

    private void syncLocks() {
        if (this.radiusValue != null) {
            boolean var1 = WorldSystem.performancePreset() != null;
            String var2 = Texts.tr("world.preset_lock");
            if (this.detailButton != null) {
                this.detailButton.lock(var1, var2);
                String var3 = this.detailLabel();
                if (!this.detailButton.getMessage().getString().equals(var3)) {
                    this.detailButton.setLabel(var3);
                }
            }

            this.systemButton.lock(false, var2);
            this.shadowButton.lock(var1, var2);
            this.activityButton.lock(var1, var2);
            this.originalButton.lock(var1, var2);
            this.avoidButton.lock(var1, var2);
            this.pushButton.lock(var1, var2);
            this.pushRadiusValue.lock(var1 || !WorldSystem.avoidPlayers, var1 ? var2 : Texts.tr("world.avoid_players_tip"));
            String var7 = ClientBehavior.locked() ? Texts.tr("world.behavior_permission") : var2;
            this.environmentButton.lock(var1 || ClientBehavior.locked(), var7);
            this.environmentConfigButton.lock(var1 || ClientBehavior.locked(), var7);
            this.footstepsButton.lock(var1, var2);
            String var4 = var1 ? var2 : Texts.tr("world.active_locked");
            this.radiusValue.lock(var1 || !WorldSystem.activeEnabled, var4);
            this.visibleRadiusValue.lock(var1, var2);
            this.budgetValue.lock(var1 || !WorldSystem.activeEnabled, var4);
            String var5 = var1 ? var2 : Texts.tr("world.original_locked");
            this.totalValue.lock(var1 || WorldSystem.useEmitterCounts, var5);
            this.standingValue.lock(WorldSystem.serverComputeActive ? ClientBehavior.locked() : var1 || WorldSystem.useEmitterCounts, WorldSystem.serverComputeActive ? Texts.tr("world.behavior_permission") : var5);
            this.ragdollButton.tip(Texts.tr(WorldSystem.localWorld ? "world.ragdoll_local_tip" : "world.ragdoll_tip"));
            this.ragdollButton.lock(!WorldSystem.localWorld && (!WorldSystem.serverComputeActive || !WorldSystem.mayManageRagdolls), Texts.tr(WorldSystem.serverComputeActive ? "world.ragdoll_permission" : "world.ragdoll_sync_required"));
            String var6 = this.syncLockReason();
            this.serverComputeButton.lock(var6 != null, var6);
        }
    }

    private UiButton row(UiRect var1, String var2, int var3, UiButton.Press var4, String var5) {
        UiButton var6 = (new UiButton(var1.x(), var1.y() + (var1.h() - this.rowHeight) / 2, var1.w(), this.rowHeight, var2, var3, UiButton.Style.ROW, false, true, var4)).accent(this.accent).tip(var5);
        this.addRenderableWidget(var6);
        return var6;
    }

    private UiValue value(UiRect var1, int var2, double var3, double var5, double var7, DoubleSupplier var9, DoubleConsumer var10, String var11) {
        UiValue var12 = (new UiValue(var1.right() - var2, var1.y() + (var1.h() - this.rowHeight) / 2, var2, this.rowHeight, var3, var5, var7, var9, var10, 0, var2 < 64)).tip(var11);
        this.addRenderableWidget(var12);
        return var12;
    }

    private void setActiveRadius(double var1) {
        boolean var3 = WorldSystem.viewPrioritizedActivity();
        WorldSystem.activeRadius = (int)Math.round(var1);
        WorldSystem.save();
        if (!var3 && WorldSystem.viewPrioritizedActivity()) {
            SystemToast.addOrUpdate(this.minecraft.getToasts(), VIEW_ACTIVITY_NOTICE, Component.translatable("bustling.world.active"), Component.translatable("bustling.world.camera_exclusion_notice"));
        }

    }

    private void drawStatus(GuiGraphics var1, UiRect var2, String var3, String var4, int var5) {
        PanelSkin.status(var1, var2, var3, var4, var5);
    }

    protected void drawContent(GuiGraphics var1, int var2, int var3, float var4) {
        this.systemButton.setSelected(WorldSystem.enabled);
        this.shadowButton.setSelected(WorldSystem.shadows);
        this.dynamicLightButton.setSelected(CrowdDynamicLights.isEnabled());
        this.activityButton.setSelected(WorldSystem.activeEnabled);
        this.originalButton.setSelected(WorldSystem.useEmitterCounts);
        this.avoidButton.setSelected(WorldSystem.avoidBlocks);
        this.pushButton.setSelected(WorldSystem.avoidPlayers);
        this.environmentButton.setSelected(ClientBehavior.environment());
        this.footstepsButton.setSelected(WorldSystem.footsteps);
        this.equipmentButton.setSelected(WorldSystem.showEquipment);
        this.ragdollButton.setSelected(WorldSystem.ragdollCombat);
        this.serverComputeButton.setSelected(WorldSystem.serverComputeActive);
        int var5 = WorldSystem.enabled && ClientBehavior.environment() ? WorldSystem.environmentPercent() : -1;
        if (ClientBehavior.remote != null && this.minecraft.level != null && this.minecraft.player != null && var5 >= 0) {
            var5 = (int)Math.round(100.0D * ClientBehavior.remote.target(this.minecraft.level, this.minecraft.player.blockPosition()));
        }

        this.syncLocks();
        if (this.page == 2) {
            this.support.drawContent(var1, var2, var3, this.accent);
        } else {
            UiKit.sectionCard(var1, this.leftCard, -1);
            UiKit.sectionCard(var1, this.rightCard, -1);
        }

        if (this.page == 0) {
            PanelSkin.readoutStrip(var1, this.rightRows[4]);
            if (this.showFooter && this.detailButton.getY() == this.presetBand.y()) {
                PanelSkin.readoutStrip(var1, this.leftRows[4]);
                this.drawStatus(var1, this.leftRows[4], Texts.tr("world.compute_source"), Texts.tr(WorldSystem.serverComputeActive ? "world.compute_server" : "world.compute_client"), WorldSystem.serverComputeActive ? 9686698 : this.accent);
            }

            this.drawStatus(var1, this.rightRows[4], Texts.tr("world.crowd_mode"), Texts.tr(WorldSystem.ragdollCombat ? "perf.mode_ragdoll" : "world.mode_ghost"), WorldSystem.ragdollCombat ? 15250050 : this.accent);
            UiKit.labeledRow(var1, this.font, this.rightRows[1], this.compactFieldWidth, 4, 33, Texts.tr("world.active_radius_short"), UiTheme.muted, UiTheme.muted);
            UiKit.labeledRow(var1, this.font, this.leftRows[2], this.compactFieldWidth, 4, 34, this.panelW < 280 ? Texts.tr("common.stand_short") : Texts.tr("common.stand_ratio"), UiTheme.muted, UiTheme.muted);
            UiKit.labeledRow(var1, this.font, this.rightRows[2], this.fieldWidth, 4, 24, Texts.tr("common.people"), UiTheme.muted, UiTheme.muted);
            UiKit.labeledRow(var1, this.font, this.leftRows[3], this.compactFieldWidth, 4, 41, Texts.tr("world.cpu_budget"), UiTheme.muted, UiTheme.muted);
            UiKit.labeledRow(var1, this.font, this.rightRows[3], this.compactFieldWidth, 4, 32, Texts.tr("world.visible_radius_short"), UiTheme.muted, UiTheme.muted);
        } else if (this.page == 1) {
            UiKit.labeledRow(var1, this.font, this.rightRows[2], this.compactFieldWidth, 4, 13, this.panelW < 260 ? Texts.tr("common.radius") : Texts.tr("world.push_radius"), UiTheme.muted, UiTheme.muted);
            PanelSkin.readoutStrip(var1, this.rightRows[3]);
            String envVal = var5 >= 0 ? var5 + "%" : Texts.tr("world.env_off");
            this.drawStatus(var1, this.rightRows[3], Texts.tr(this.panelW<300?"world.env_compact":"world.environment_config"), envVal, var5 >= 0 ? 0x62C88E : UiTheme.dim);
        }

        if (this.showFooter) {
            UiKit.rule(var1, this.footerRule.x(), this.footerRule.y(), this.footerRule.w());
            Font var6 = Minecraft.getInstance().font;
            UiKit.text(var1, Texts.tr("world.presets"), this.presetBand.x(), this.presetBand.y() + 3, UiTheme.muted);
            PerformancePreset var7 = WorldSystem.performancePreset();
            String var8 = var7 == null ? Texts.tr("world.preset_custom") : Texts.tr("world.preset_" + var7.key());
            int var9 = var7 == null ? UiTheme.dim : (UiStyle.orbit() ? UiTheme.text : -16777216 | var7.color);
            int var10 = (this.detailButton.getY() == this.presetBand.y() ? this.detailButton.getX() : this.plannerLeftX) - this.presetNameX - 5;
            if (var10 >= 18) {
                UiKit.text(var1, UiKit.ellipsis(var6, var8, var10), this.presetNameX, this.presetBand.y() + 3, var9);
            }

            String var11 = !WorldSystem.enabled ? Texts.tr("world.disabled") : (WorldSystem.activeEnabled ? Texts.tr(WorldSystem.viewPrioritizedActivity() ? "world.focus_readout" : "world.standard_readout", new Object[]{WorldSystem.activeRadius}) : Texts.tr("world.static"));
            String var12 = Texts.tr("common.planned", new Object[]{WorldSystem.totalPlanned()});
            drawSummary(var1, var6, var11, var12);
        }

    }

    private void drawSummary(GuiGraphics g, Font face, String mode, String count) {
        UiRect band = this.statusBand;
        int y = band.y() - 1;
        int x = band.x();
        int w = band.w();
        int right = band.right();
        int metricWidth = Math.min(w / 2, Math.max(54, face.width(count) + 11));
        int split = right - metricWidth;
        if (!PanelSkin.hc) {
            boolean light = PanelSkin.day;
            int recess = light ? 0xCFC5AF : 0x212A31;
            int lowerEdge = light ? 0xF0E5CB : 0x414C54;
            int seam = light ? 0xB2A58D : 0x192128;
            PanelSkin.fill(g, x + 1, y, w - 2, 1, seam);
            PanelSkin.fill(g, x, y + 1, w, 11, recess);
            PanelSkin.fill(g, x + 1, y + 12, w - 2, 1, lowerEdge);
            PanelSkin.fill(g, split, y + 3, 1, 7, seam);
            PanelSkin.fill(g, split + 1, y + 3, 1, 7, lowerEdge);
            // A small etched activity meter, separate from the three interactive preset lamps.
            int ink = WorldSystem.enabled ? (light ? 0x426967 : 0x87BAAF) : UiTheme.dim;
            for (int i=0; i<3; i++) {
                int h = 2 + i*2;
                PanelSkin.fill(g, x+4+i*3, y+9-h, 2, h, i==0 || (WorldSystem.enabled && WorldSystem.activeEnabled) ? ink : seam);
            }
        }
        int offset = PanelSkin.hc ? 2 : 16;
        UiKit.text(g, UiKit.ellipsis(face, mode, Math.max(0, split-x-offset-3)), x+offset, y+3, WorldSystem.enabled ? UiTheme.muted : UiTheme.dim);
        UiKit.textRight(g, UiKit.ellipsis(face, count, metricWidth-9), right-4, y+3, UiTheme.muted);
    }

    private final HangingTag tag = new HangingTag();

    protected void drawOverlay(GuiGraphics var1, int var2, int var3) {
        long var4 = Util.getMillis();
        this.leverDegrees = WheelSet.draw(var1, var2, var3, this.left, this.top, this.panelW, this.width, this.height, this.page, this.support, this.gearAngles, this.leverDegrees, targetLeverDegrees(), this.lastOverlayMs, var4);
        tag.render(var1,var2,var3,left,top,top+panelH,var4,hitLeftGear(var2,var3)==2);
        this.lastOverlayMs = var4;
    }
}
