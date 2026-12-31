package dev.bustling;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.client.event.ScreenEvent;

/**
 * Floating 3D leader preview on preset hover (SquadPresetScreen & JurisdictionScreen)
 * and persistent red-theme framing for FLEE squad cards in SquadCardScreen.
 */
final class PresetPreviewPopup {
    private static final Map<String, Long> RETRY_AFTER = new HashMap<>();

    private static Field presetRowsField, presetListX, presetListY, presetListW, presetListH;
    private static Method rowRectPreset, rowRectX, rowRectY, rowRectW, rowRectH;

    private static Field jsActiveTab, jsForcesView, jsPresetCards, jsDraggingActive, jsCardMenu;
    private static Field jsSideX, jsListTop, jsListBottom;
    private static Method presetCardPreset, presetCardX, presetCardY, presetCardW, presetCardH;

    private static Field scCards, scGridX, scGridY, scGridW, scGridH;
    private static Method ucRole, ucX, ucY, ucW, ucH;

    private static boolean reflectionInit;

    private PresetPreviewPopup() {}

    static void onScreenRenderPost(ScreenEvent.Render.Post event) {
        Screen screen = event.getScreen();
        if (screen == null) return;
        ensureReflection();
        GuiGraphics gg = event.getGuiGraphics();
        int mouseX = event.getMouseX();
        int mouseY = event.getMouseY();
        if (screen instanceof SquadPresetScreen sps) {
            if (!sps.hasContextMenu()) drawForPresetScreen(sps, gg, mouseX, mouseY);
        } else if (screen instanceof JurisdictionScreen js) {
            drawForJurisdictionScreen(js, gg, mouseX, mouseY);
        }
    }

    private static void ensureReflection() {
        if (reflectionInit) return;
        reflectionInit = true;
        try {
            presetRowsField = field(SquadPresetScreen.class, "rows");
            presetListX = field(SquadPresetScreen.class, "listX");
            presetListY = field(SquadPresetScreen.class, "listY");
            presetListW = field(SquadPresetScreen.class, "listW");
            presetListH = field(SquadPresetScreen.class, "listH");
            Class<?> rr = Class.forName("dev.bustling.SquadPresetScreen$RowRect");
            rowRectPreset = method(rr, "preset");
            rowRectX = method(rr, "x");
            rowRectY = method(rr, "y");
            rowRectW = method(rr, "w");
            rowRectH = method(rr, "h");
        } catch (Throwable ignored) {
        }
        try {
            jsActiveTab = field(JurisdictionScreen.class, "activeTab");
            jsForcesView = field(JurisdictionScreen.class, "forcesView");
            jsPresetCards = field(JurisdictionScreen.class, "presetCards");
            jsDraggingActive = field(JurisdictionScreen.class, "draggingActive");
            jsCardMenu = field(JurisdictionScreen.class, "cardMenu");
            jsSideX = field(JurisdictionScreen.class, "sideX");
            jsListTop = field(JurisdictionScreen.class, "listTop");
            jsListBottom = field(JurisdictionScreen.class, "listBottom");
            Class<?> pc = Class.forName("dev.bustling.JurisdictionScreen$PresetCard");
            presetCardPreset = method(pc, "preset");
            presetCardX = method(pc, "x");
            presetCardY = method(pc, "y");
            presetCardW = method(pc, "w");
            presetCardH = method(pc, "h");
        } catch (Throwable ignored) {
        }
        try {
            scCards = field(SquadCardScreen.class, "cards");
            scGridX = field(SquadCardScreen.class, "gridX");
            scGridY = field(SquadCardScreen.class, "gridY");
            scGridW = field(SquadCardScreen.class, "gridW");
            scGridH = field(SquadCardScreen.class, "gridH");
            Class<?> uc = Class.forName("dev.bustling.SquadCardScreen$UnitCard");
            ucRole = method(uc, "role");
            ucX = method(uc, "x");
            ucY = method(uc, "y");
            ucW = method(uc, "w");
            ucH = method(uc, "h");
        } catch (Throwable ignored) {
        }
    }

    private static Field field(Class<?> owner, String name) throws Exception {
        Field f = owner.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static Method method(Class<?> owner, String name) throws Exception {
        Method m = owner.getDeclaredMethod(name);
        m.setAccessible(true);
        return m;
    }

    /** Requirement #8: give FLEE cards in SquadCardScreen a clear red theme outline even when not hovered. */
    private static void drawFleeCardAccents(SquadCardScreen sc, GuiGraphics gg, int mouseX, int mouseY) {
        if (scCards == null || ucRole == null) return;
        try {
            List<?> cards = (List<?>) scCards.get(sc);
            if (cards == null || cards.isEmpty()) return;
            int gx = scGridX.getInt(sc);
            int gy = scGridY.getInt(sc);
            int gw = scGridW.getInt(sc);
            int gh = scGridH.getInt(sc);
            if (gw <= 4 || gh <= 4) return;
            int red = Desk.error();
            gg.flush();
            gg.enableScissor(gx + 1, gy + 1, gx + gw - 1, gy + gh - 1);
            try {
                for (Object card : cards) {
                    if (card == null) continue;
                    Object role = ucRole.invoke(card);
                    if (role != CrowdTeams.CombatRole.FLEE) continue;
                    int x = (Integer) ucX.invoke(card);
                    int y = (Integer) ucY.invoke(card);
                    int w = (Integer) ucW.invoke(card);
                    int h = (Integer) ucH.invoke(card);
                    boolean hover = Desk.hit(mouseX, mouseY, x, y, w, h);
                    int borderCol = hover ? red : UiTheme.mix(Desk.rim(), red, 0.72);
                    PanelSkin.edge(gg, x, y, w, h, borderCol);
                    PanelSkin.fill(gg, x + 1, y + 1, w - 2, 2, red);
                }
            } finally {
                gg.disableScissor();
            }
        } catch (Throwable ignored) {
        }
    }

    /** Requirement #9: show leader 3D preview when hovering a preset in SquadPresetScreen. */
    private static void drawForPresetScreen(SquadPresetScreen screen, GuiGraphics gg, int mouseX, int mouseY) {
        if (presetRowsField == null || rowRectPreset == null) return;
        try {
            int lx = presetListX.getInt(screen);
            int ly = presetListY.getInt(screen);
            int lw = presetListW.getInt(screen);
            int lh = presetListH.getInt(screen);
            if (!Desk.hit(mouseX, mouseY, lx, ly, lw, lh)) return;
            List<?> rows = (List<?>) presetRowsField.get(screen);
            if (rows == null || rows.isEmpty()) return;
            for (Object row : rows) {
                if (row == null) continue;
                int x = (Integer) rowRectX.invoke(row);
                int y = (Integer) rowRectY.invoke(row);
                int w = (Integer) rowRectW.invoke(row);
                int h = (Integer) rowRectH.invoke(row);
                if (Desk.hit(mouseX, mouseY, x, y, w, h)) {
                    SquadPresets.Preset preset = (SquadPresets.Preset) rowRectPreset.invoke(row);
                    if (preset != null) {
                        int popW = Math.min(104, Math.max(76, screen.width - 12));
                        int popH = Math.min(136, Math.max(96, screen.height - 12));
                        int panelRight = lx + lw + 10;
                        int px = panelRight + popW + 6 <= screen.width ? panelRight
                                : (lx - 10 - popW >= 4 ? lx - 10 - popW : Compat1201.clamp(mouseX + 14, 4, Math.max(4, screen.width - popW - 4)));
                        // Prevent overlapping hovered row on ultra-narrow screens
                        if (px < lx + lw && px + popW > lx) {
                            px = Math.max(4, Math.min(screen.width - popW - 4, lx + lw - popW));
                        }
                        int py = Compat1201.clamp(y - 24, 6, Math.max(6, screen.height - popH - 6));
                        drawLeaderPopup(gg, preset, px, py, popW, popH, mouseX, mouseY);
                    }
                    return;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** Requirement #9: show leader 3D preview when hovering a preset card in JurisdictionScreen Forces -> Presets tab. */
    private static void drawForJurisdictionScreen(JurisdictionScreen screen, GuiGraphics gg, int mouseX, int mouseY) {
        if (jsPresetCards == null || presetCardPreset == null) return;
        try {
            if (jsDraggingActive.getBoolean(screen) || jsCardMenu.get(screen) != null) return;
            Object tab = jsActiveTab.get(screen);
            Object view = jsForcesView.get(screen);
            if (tab == null || !"FORCES".equals(tab.toString())) return;
            if (view == null || !"PRESETS".equals(view.toString())) return;
            int top = jsListTop.getInt(screen) + 48;
            int bottom = jsListBottom.getInt(screen);
            if (mouseY < top || mouseY > bottom) return;
            List<?> cards = (List<?>) jsPresetCards.get(screen);
            if (cards == null || cards.isEmpty()) return;
            for (Object card : cards) {
                if (card == null) continue;
                int x = (Integer) presetCardX.invoke(card);
                int y = (Integer) presetCardY.invoke(card);
                int w = (Integer) presetCardW.invoke(card);
                int h = (Integer) presetCardH.invoke(card);
                if (Desk.hit(mouseX, mouseY, x, y, w, h)) {
                    SquadPresets.Preset preset = (SquadPresets.Preset) presetCardPreset.invoke(card);
                    if (preset != null) {
                        int popW = Math.min(104, Math.max(76, screen.width - 12));
                        int popH = Math.min(136, Math.max(96, screen.height - 12));
                        int sideX = jsSideX.getInt(screen);
                        int px = sideX - popW - 8 >= 4 ? sideX - popW - 8
                                : Compat1201.clamp(x + w + 8, 4, Math.max(4, screen.width - popW - 4));
                        int py = Compat1201.clamp(y - 20, 6, Math.max(6, screen.height - popH - 6));
                        drawLeaderPopup(gg, preset, px, py, popW, popH, mouseX, mouseY);
                    }
                    return;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void drawLeaderPopup(GuiGraphics gg, SquadPresets.Preset preset,
                                        int x, int y, int w, int h, int mouseX, int mouseY) {
        SquadPresets.MobSpec leader = (preset.mobs() != null && !preset.mobs().isEmpty())
                ? Compat1201.first(preset.mobs()) : null;
        CrowdData.Emitter.MobWeight previewMob = leader != null
                ? new CrowdData.Emitter.MobWeight(
                        leader.id() == null || leader.id().isBlank() ? "bustling:steve" : leader.id(),
                        1.0,
                        leader.nbt() == null ? "" : leader.nbt(),
                        leader.name() == null ? "" : leader.name())
                : new CrowdData.Emitter.MobWeight("bustling:steve", 1.0, "", "");
        CrowdLoadouts.Profile equip = leader != null && leader.equipment() != null
                ? leader.equipment()
                : preset.equipment();
        CrowdTeams.CombatRole role = leader != null && leader.role() != null
                ? leader.role()
                : (CrowdLoadouts.hasRangedMainhand(equip) ? CrowdTeams.CombatRole.RANGED : CrowdTeams.CombatRole.MELEE);
        int roleColor = role == CrowdTeams.CombatRole.RANGED ? Desk.sea()
                : (role == CrowdTeams.CombatRole.FLEE ? Desk.error() : Desk.brass());

        long now = System.currentTimeMillis();
        String retryKey = preset.id() + ":" + previewMob.id;
        boolean allowRetry = RETRY_AFTER.getOrDefault(retryKey, 0L) <= now;

        gg.flush();
        gg.pose().pushPose();
        try {
            gg.pose().translate(0.0f, 0.0f, 395.0f);
            // Soft shadow
            PanelSkin.fill(gg, x + 2, y + 3, w, h, 0x101C25);
            Desk.card(gg, x, y, w, h);
            PanelSkin.edge(gg, x, y, w, h, roleColor);
            PanelSkin.fill(gg, x + 1, y + 1, w - 2, 2, roleColor);

            // Header: "队长形象" + Role badge
            String roleText = JurisdictionScreen.combatRoleLabel(role);
            int badgeW = Math.max(24, Desk.fw(roleText) + 6);
            int badgeX = x + w - badgeW - 4;
            int badgeY = y + 5;
            PanelSkin.fill(gg, badgeX, badgeY, badgeW, 11, UiTheme.mix(Desk.bed(), roleColor, 0.22));
            PanelSkin.edge(gg, badgeX, badgeY, badgeW, 11, roleColor);
            PanelSkin.textCenter(gg, Desk.cut(roleText, badgeW - 2), badgeX + badgeW / 2, badgeY + 2, Desk.ink());

            String header = Texts.tr("preset.preview_leader");
            PanelSkin.text(gg, Desk.cut(header, badgeX - x - 8), x + 5, y + 6, Desk.soft());

            // 3D Leader preview viewport
            int vx = x + 4;
            int vy = y + 19;
            int vw = w - 8;
            int vh = 86;
            PanelSkin.fill(gg, vx, vy, vw, vh, Desk.well());
            PanelSkin.edge(gg, vx, vy, vw, vh, Desk.rim());
            boolean shown = FieldPreview.show(
                    gg, previewMob, "preset:" + preset.id(), "preset-hover-ysm", 0, equip,
                    vx + 1, vy + 1, vw - 2, vh - 2, mouseX, mouseY, now, allowRetry, 1.0f);
            if (!shown && allowRetry) {
                RETRY_AFTER.put(retryKey, now + 1200L);
            }

            // Leader name + formation summary
            gg.pose().pushPose();
            try {
                gg.pose().translate(0.0f, 0.0f, 380.0f);
                String rawLeaderName = leader != null ? leader.name() : "";
                String leaderLabel = FieldPreview.label(previewMob, rawLeaderName);
                PanelSkin.textCenter(gg, Desk.cut(leaderLabel, w - 8), x + w / 2, vy + vh + 5, Desk.ink());
                String summary = preset.copies() + "×" + preset.size()
                        + " · " + JurisdictionScreen.modeLabelPublic(preset.mode());
                PanelSkin.textCenter(gg, Desk.cut(summary, w - 8), x + w / 2, vy + vh + 17, Desk.soft());
            } finally {
                gg.pose().popPose();
            }
            gg.flush();
        } finally {
            gg.pose().popPose();
        }
    }
}
