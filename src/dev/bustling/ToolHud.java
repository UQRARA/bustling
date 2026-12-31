package dev.bustling;

import dev.bustling.ToolConfig.Mode;
import dev.bustling.ToolItems.Kind;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

public final class ToolHud {
    private static final int MARGIN = 8;
    private static final int PADDING = 6;
    private static final int BOTTOM_CLEARANCE = 72;
    private static final int BACKGROUND = -450219715;
    private static final int OUTLINE = -300475614;
    private static final int TEXT = -856346;
    private static final int AREA = 8835030;
    private static final int PATH = 15191943;
    private static final int DELETE = 15178384;
    private static final int EDIT = 9883556;
    private static final int WORLD = 9547738;
    private static final int COPY = 13084031;
    private static String notice = "";
    private static Object noticeWorld;
    private static ToolItems.Kind lastHeldKind;
    private static long noticeUntilTick;
    private static long noticeUntilNanos;

    private ToolHud() {
    }

    public static void notify(String var0) {
        if (var0 != null && !var0.isBlank()) {
            Minecraft var1 = Minecraft.getInstance();
            if (var1.level != null && var1.player != null) {
                String var2 = var0.replace('\n', ' ').replace('\r', ' ').trim();
                int var3 = var2.codePointCount(0, var2.length());
                if (var3 > 512) {
                    var2 = var2.substring(0, var2.offsetByCodePoints(0, 512));
                }

                notice = var2;
                noticeWorld = var1.level;
                noticeUntilTick = var1.level.getGameTime() + 80L;
                noticeUntilNanos = System.nanoTime() + 4000000000L;
            }
        }
    }

    public static void message(Player var0, Component var1, boolean var2) {
        if (var1 != null) {
            notify(var1.getString());
        }

    }

    public static void flash() {
        SelectionTool.noteStateChanged();
    }

    private static String group(CrowdData.Emitter var0) {
        if (var0 != null && var0.id != null && !var0.id.isBlank()) {
            if (NodeGeometry.inverted(var0)) {
                return Texts.tr("common.area_inverted_id", new Object[]{var0.id});
            } else if (InfoPoints.isPoint(var0)) {
                return Texts.tr("point." + InfoPoints.type(var0).key());
            } else if (SoundDeviceData.isSoundDevice(var0)) {
                String code = SoundDeviceData.nodeLabel(var0);
                return code.isEmpty() ? Texts.tr("common.sound_device") : Texts.tr("sound_device.title_node", code);
            } else if (DiffuserData.isDiffuser(var0)) {
                return Texts.tr("common.device");
            } else {
                int var1 = WorldSystem.enabled ? WorldSystem.count(var0) : var0.count;
                if (var1 <= 0) {
                    return var0.id;
                } else {
                    boolean var2 = WorldSystem.ragdollCombat;
                    String var3 = var2 ? Texts.tr("common.population_alive", new Object[]{CrowdRagdolls.aliveCount(var0, var1), var1}) : Texts.tr("common.population", new Object[]{var1});
                    if (var2 && CrowdRagdolls.deadCount(var0) > 0) {
                        Minecraft var4 = Minecraft.getInstance();
                        return var0.id + " · " + var3 + " · " + Texts.tr("crowd.respawn_in", new Object[]{CrowdRagdolls.formatRespawnCountdown(var4.level)});
                    } else {
                        return var0.id + " · " + var3;
                    }
                }
            }
        } else {
            return Texts.tr("common.not_selected");
        }
    }

    private static String status(Minecraft var0, ItemStack var1) {
        if (ToolItems.isRegion(var1)) {
            String var10000;
            switch (ToolConfig.mode) {
                case AREA:
                    var10000 = ToolConfig.invertedArea ? "common.area_inverted" : "common.area";
                    break;
                case PATH:
                    var10000 = "common.path";
                    break;
                case DELETE:
                    var10000 = "common.delete";
                    break;
                case NODES:
                    var10000 = "node.title";
                    break;
                default:
                    throw new MatchException((String)null, (Throwable)null);
            }

            String var6 = Texts.tr(var10000);
            if (ToolConfig.mode == Mode.NODES) {
                return Texts.tr("hud.separator", new Object[]{var6, NodeTool.status(var0)});
            } else {
                CrowdData.Emitter var7 = ToolAim.current(var0).target();
                String var4 = group(var7);
                if (ToolConfig.mode == Mode.AREA && !SelectionTool.areaPoints().isEmpty()) {
                    var4 = Texts.tr("hud.area_points", new Object[]{SelectionTool.areaPoints().size()});
                }

                CrowdData.Emitter var5 = SelectionTool.activePath;
                if (ToolConfig.mode == Mode.PATH && var5 != null) {
                    var4 = Texts.tr("hud.path_points", new Object[]{group(var5), var5.path == null ? 0 : var5.path.size()});
                }

                return Texts.tr("hud.separator", new Object[]{var6, var4});
            }
        } else if (ToolItems.isObject(var1)) {
            if (EditTool.groundMode) {
                return Texts.tr("hud.separator", new Object[]{Texts.tr("hud.ground"), group(EditTool.selected())});
            } else {
                return EditTool.selectMode ? Texts.tr("hud.separator", new Object[]{Texts.tr("hud.pick"), group(EditTool.selected())}) : Texts.tr("hud.separator", new Object[]{Texts.tr("common.editor"), group(ToolAim.current(var0).target())});
            }
        } else if (ToolItems.kind(var1) == Kind.POINT) {
            return Texts.tr("hud.separator", new Object[]{Texts.tr(InfoPointTool.modeKey()), InfoPointTool.hudDetail(var0)});
        } else if (ToolItems.kind(var1) == Kind.DISTRICT) {
            return DistrictTool.hudStatus(var0);
        } else if (ToolItems.isCopy(var1)) {
            return Texts.tr("hud.separator", new Object[]{Texts.tr("common.copy"), CopyTool.stateText()});
        } else if (ToolItems.isSettings(var1)) {
            String var2 = WorldSystem.useEmitterCounts ? Texts.tr("world.layout_counts") : Texts.tr("world.local_cap", new Object[]{WorldSystem.maxTotal});
            String var3 = WorldSystem.activeEnabled ? Texts.tr(WorldSystem.viewPrioritizedActivity() ? "world.focus_readout" : "world.standard_readout", new Object[]{WorldSystem.activeRadius}) : Texts.tr("world.passive");
            return Texts.tr("hud.separator", new Object[]{Texts.tr("common.settings"), var2 + " · " + var3});
        } else if (ToolItems.isSoundDevice(var1)) {
            return Texts.tr("hud.separator", new Object[]{Texts.tr("common.sound_device"), SoundDeviceClient.hudStatus(var0.level)});
        } else {
            return null;
        }
    }

    private static int accent(ItemStack var0) {
        if (ToolItems.kind(var0) == Kind.POINT) {
            return InfoPointTool.color();
        } else if (ToolItems.kind(var0) == Kind.DISTRICT) {
            return DistrictTool.accentColor();
        } else if (ToolItems.isRegion(var0)) {
            int var10000;
            switch (ToolConfig.mode) {
                case AREA:
                    var10000 = 8835030;
                    break;
                case PATH:
                    var10000 = 15191943;
                    break;
                case DELETE:
                    var10000 = 15178384;
                    break;
                case NODES:
                    var10000 = 12429805;
                    break;
                default:
                    throw new MatchException((String)null, (Throwable)null);
            }

            return var10000;
        } else if (ToolItems.isObject(var0)) {
            return 9883556;
        } else if (ToolItems.isSoundDevice(var0)) {
            return SoundDeviceClient.activeChannelColor();
        } else {
            return ToolItems.isSettings(var0) ? 9547738 : 13084031;
        }
    }

    private static int tint(int var0) {
        int var1 = 168 + (var0 >> 16 & 255);
        int var2 = 196 + (var0 >> 8 & 255);
        int var3 = 244 + (var0 & 255);
        return -452984832 | var1 / 5 << 16 | var2 / 5 << 8 | var3 / 5;
    }

    private static String fit(Font var0, String var1, int var2) {
        if (var1 != null && var2 > 0) {
            if (var0.width(var1) <= var2) {
                return var1;
            } else {
                String var3 = "…";
                if (var0.width(var3) > var2) {
                    return "";
                } else {
                    int var4 = 0;
                    int var5 = var1.codePointCount(0, var1.length());

                    while(var4 < var5) {
                        int var6 = (var4 + var5 + 1) / 2;
                        String var7 = var1.substring(0, var1.offsetByCodePoints(0, var6));
                        if (var0.width(var7 + var3) <= var2) {
                            var4 = var6;
                        } else {
                            var5 = var6 - 1;
                        }
                    }

                    return var1.substring(0, var1.offsetByCodePoints(0, var4)) + var3;
                }
            }
        } else {
            return "";
        }
    }

    public static void onRenderGui(RenderGuiEvent.Post var0) {
        Minecraft var1 = Minecraft.getInstance();
        if (var1.level != null && var1.player != null && var1.screen == null) {
            ItemStack var2 = var1.player.getMainHandItem();
            ToolItems.Kind var3 = ToolItems.kind(var2);
            if (var3 != lastHeldKind) {
                lastHeldKind = var3;
                notice = "";
                noticeUntilTick = 0L;
                noticeUntilNanos = 0L;
            }

            if (ToolItems.isRegion(var2) || ToolItems.isObject(var2) || ToolItems.isCopy(var2) || ToolItems.isSettings(var2) || var3 == Kind.POINT || var3 == Kind.DISTRICT || var3 == Kind.SOUND_DEVICE) {
                String var4 = status(var1, var2);
                GuiGraphics var5 = var0.getGuiGraphics();
                int var6 = var5.guiWidth() - 16;
                int var7 = var5.guiHeight() - 16;
                if (var6 > 12 && var7 >= 20) {
                    String var8 = fit(var1.font, var4, var6 - 12);
                    boolean var9 = !notice.isEmpty() && noticeWorld == var1.level && var1.level.getGameTime() < noticeUntilTick && System.nanoTime() - noticeUntilNanos < 0L;
                    String var10 = NodeTool.active(var1) ? NodeTool.hint() : "";
                    String var11 = var7 >= 34 ? fit(var1.font, var9 ? notice : var10, var6 - 12) : "";
                    int var12 = Math.min(var6, Math.max(var1.font.width(var8), var1.font.width(var11)) + 12);
                    int var13 = var11.isEmpty() ? 20 : 34;
                    int var14 = (var5.guiWidth() - var12) / 2;
                    int var15 = Math.min(var5.guiHeight() - 8, Math.max(8 + var13, var5.guiHeight() - 72));
                    int var16 = var15 - var13;
                    int var17 = -16777216 | accent(var2);
                    HudSkin.tool(var5, var8, var11, var16, var15, var17, var3);
                }
            }
        }
    }
}
