package dev.bustling;

import static dev.bustling.Texts.tr;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * Clean modal for saving and applying reusable Armed Squad Presets (武装编组预设).
 * Supports Area layouts, Path layouts, and Districts uniformly.
 */
final class SquadPresetScreen extends UiScreen {
    private static final int ROW_H = 34;
    private static final int ROW_GAP = 4;

    private record RowRect(SquadPresets.Preset preset, int x, int y, int w, int h,
                           int actX, int actY, int actW, int actH,
                           int delX, int delY, int delW, int delH) {}

    private final Screen parent;
    private final CrowdData.Emitter target;
    private final CrowdTeams.Team savingTeam;
    private final String defaultName;
    private final Runnable onChanged;

    private EditBox nameBox;
    private UiButton saveBtn;
    private int listX, listY, listW, listH, scrollOffset, contentHeight;
    private final List<RowRect> rows = new ArrayList<>();
    private String notice = "";
    private int noticeColor = 0xff6ee7b7;
    private long noticeUntilMs;

    private SquadPresetScreen(Screen parent, CrowdData.Emitter target, CrowdTeams.Team savingTeam,
                              String defaultName, Runnable onChanged) {
        super(tr(savingTeam != null ? "preset.title_save" : "preset.title_load"));
        this.parent = parent;
        this.target = target;
        this.savingTeam = savingTeam;
        this.defaultName = defaultName == null ? "" : defaultName;
        this.onChanged = onChanged;
    }

    static SquadPresetScreen openLoad(Screen parent, CrowdData.Emitter target, Runnable onApplied) {
        return new SquadPresetScreen(parent, target, null, "", onApplied);
    }

    static SquadPresetScreen openSave(Screen parent, CrowdData.Emitter source, CrowdTeams.Team team,
                                      String defaultName, Runnable onSaved) {
        return new SquadPresetScreen(parent, source, team, defaultName, onSaved);
    }

    private boolean isSaveMode() { return savingTeam != null; }

    @Override protected Screen parentScreen() { return parent; }
    @Override protected int nominalWidth() { return 316; }
    @Override protected int nominalHeight() { return 238; }
    @Override protected int accentColor() { return 0xF59E0B; }
    @Override protected int titleIcon() { return UiIcons.EQUIPMENT; }
    @Override protected boolean showReset() { return false; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected String backgroundMode() { return "edit"; }

    @Override protected void buildWidgets() {
        UiRect area = bodyRect;
        int curY = area.y();
        nameBox = null;
        saveBtn = null;

        if (isSaveMode()) {
            int saveW = 68;
            int boxY = curY + 15;
            nameBox = addRenderableWidget(new EditBox(font, area.x() + 4, boxY,
                    Math.max(60, area.w() - saveW - 12), 16, Component.literal(tr("preset.name_label"))));
            nameBox.setMaxLength(SquadPresets.MAX_NAME_LEN);
            nameBox.setHint(Component.literal(tr("preset.name_hint")));
            nameBox.setValue(SquadPresets.cleanName(defaultName));
            saveBtn = addRenderableWidget(new UiButton(area.right() - saveW - 4, boxY, saveW, 16,
                    tr("preset.save_btn"), UiIcons.ACT_PLUS, UiButton.Style.BUTTON, this::doSave).accent(0x34D399));
            curY += 42;
        }

        listX = area.x();
        listY = curY + 12;
        listW = area.w();
        listH = Math.max(40, area.bottom() - listY - 14);
        rebuildRows();
        if (nameBox != null) setInitialFocus(nameBox);
    }

    private void showNotice(String msg, int color) {
        notice = msg == null ? "" : msg;
        noticeColor = color;
        noticeUntilMs = System.currentTimeMillis() + 3000L;
    }

    private void doSave() {
        if (!isSaveMode() || target == null || savingTeam == null) return;
        String name = nameBox != null ? nameBox.getValue() : defaultName;
        SquadPresets.Preset saved = SquadPresets.capture(name, target, savingTeam);
        if (saved == null) {
            ToolSounds.remove();
            showNotice(tr("preset.limit_reached"), 0xfffda4af);
            return;
        }
        ToolSounds.commit();
        if (onChanged != null) onChanged.run();
        showNotice(tr("preset.saved_ok", saved.name()), 0xff6ee7b7);
        rebuildRows();
    }

    private void doApply(SquadPresets.Preset preset) {
        if (preset == null || target == null || !ClientCrowdStore.planningReady()) return;
        if (SquadPresets.applyTo(preset, target)) {
            CrowdData.save();
            WorldSystem.invalidate();
            ToolSounds.commit();
            if (onChanged != null) onChanged.run();
            if (minecraft != null) minecraft.setScreen(parent);
        } else {
            ToolSounds.remove();
            showNotice(tr("preset.apply_full"), 0xfffda4af);
        }
    }

    private void doOverwrite(SquadPresets.Preset existing) {
        if (!isSaveMode() || existing == null) return;
        if (nameBox != null) nameBox.setValue(existing.name());
        doSave();
    }

    private void doDelete(SquadPresets.Preset preset) {
        if (preset == null) return;
        if (SquadPresets.delete(preset.id())) {
            ToolSounds.deleted();
            showNotice(tr("preset.deleted_ok", preset.name()), 0xfffda4af);
            rebuildRows();
        }
    }

    private void rebuildRows() {
        rows.clear();
        List<SquadPresets.Preset> presets = SquadPresets.list();
        contentHeight = Math.max(1, presets.size()) * (ROW_H + ROW_GAP);
        int maxScroll = Math.max(0, contentHeight - listH);
        scrollOffset = Math.clamp(scrollOffset, 0, maxScroll);

        int ry = listY + 2 - scrollOffset;
        int delW = 16, actW = 40;
        for (SquadPresets.Preset p : presets) {
            if (ry + ROW_H >= listY && ry <= listY + listH) {
                int delX = listX + listW - delW - 6;
                int actX = delX - actW - 3;
                int btnY = ry + (ROW_H - 16) / 2;
                rows.add(new RowRect(p, listX + 2, ry, listW - 8, ROW_H,
                        actX, btnY, actW, 16, delX, btnY, delW, 16));
            }
            ry += ROW_H + ROW_GAP;
        }
    }

    private static boolean inRect(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    @Override public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (nameBox != null && nameBox.isFocused()) {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                doSave();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                nameBox.setFocused(false);
                setFocused(null);
                return true;
            }
            return nameBox.keyPressed(keyCode, scanCode, modifiers) || true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical != 0 && inRect(x, y, listX, listY, listW, listH)) {
            int maxScroll = Math.max(0, contentHeight - listH);
            if (maxScroll > 0) {
                scrollOffset = Math.clamp(scrollOffset - (int) Math.round(vertical * 20), 0, maxScroll);
                rebuildRows();
                return true;
            }
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && inRect(x, y, listX, listY, listW, listH)) {
            for (RowRect r : rows) {
                if (!inRect(x, y, r.x, r.y, r.w, r.h)) continue;
                if (inRect(x, y, r.delX, r.delY, r.delW, r.delH)) {
                    doDelete(r.preset);
                    return true;
                }
                if (inRect(x, y, r.actX, r.actY, r.actW, r.actH)) {
                    if (isSaveMode()) doOverwrite(r.preset);
                    else doApply(r.preset);
                    return true;
                }
                if (!isSaveMode()) {
                    if (minecraft != null) {
                        ToolSounds.gear();
                        minecraft.setScreen(SquadCardScreen.forPreset(this, r.preset.id(), target, this::rebuildRows));
                    }
                    return true;
                } else if (nameBox != null) {
                    nameBox.setValue(r.preset.name());
                    return true;
                }
            }
        }
        return false;
    }

    private static String modeLabel(CrowdTeams.Mode mode) {
        if (mode == null) return tr("jurisdiction.mode_column");
        return switch (mode) {
            case WANDER -> tr("jurisdiction.mode_wander");
            case COLUMN -> tr("jurisdiction.mode_column");
            case DOUBLE_COLUMN -> tr("jurisdiction.mode_double");
            case WEDGE -> tr("jurisdiction.mode_wedge");
            case DIAMOND -> tr("jurisdiction.mode_diamond");
        };
    }

    @Override protected void drawContent(GuiGraphics g, int mouseX, int mouseY, float frame) {
        UiRect area = bodyRect;
        if (isSaveMode() && savingTeam != null) {
            g.fill(area.x(), area.y(), area.right(), area.y() + 36, 0xff192634);
            g.fill(area.x(), area.y(), area.x() + 2, area.y() + 36, 0xff34d399);
            int members = savingTeam.byObject() ? savingTeam.copiesCount() * savingTeam.sizePerCopy() : savingTeam.members();
            String gear = savingTeam.hasAnyEquipment() ? " · ⚔" + tr("jurisdiction.force_armed") : "";
            String summary = tr("preset.saving_summary", modeLabel(savingTeam.mode()), members) + gear;
            g.drawString(font, UiKit.ellipsis(font, summary, area.w() - 10), area.x() + 6, area.y() + 4, 0xffa7f3d0, false);
        }

        List<SquadPresets.Preset> presets = SquadPresets.list();
        String targetKind = target == null ? ""
                : JurisdictionZones.isJurisdiction(target) ? tr("preset.target_district")
                : target.isLine() ? tr("jurisdiction.layout_path") : tr("jurisdiction.layout_area");
        String header = isSaveMode()
                ? tr("preset.list_header_save", presets.size(), SquadPresets.MAX_PRESETS)
                : tr("preset.list_header_load", targetKind, presets.size());
        g.drawString(font, UiKit.ellipsis(font, header, listW), listX, listY - 10, 0xffe2e8f0, false);

        g.fill(listX, listY, listX + listW, listY + listH, 0xff121c27);
        g.renderOutline(listX, listY, listW, listH, 0xff293b4f);

        g.enableScissor(listX + 1, listY + 1, listX + listW - 1, listY + listH - 1);
        try {
            if (rows.isEmpty()) {
                g.drawString(font, UiKit.ellipsis(font, tr("preset.empty_hint"), listW - 16),
                        listX + 8, listY + 12, 0xff94a3b8, false);
            } else {
                for (RowRect r : rows) {
                    SquadPresets.Preset p = r.preset;
                    boolean hov = inRect(mouseX, mouseY, r.x, r.y, r.w, r.h);
                    g.fill(r.x, r.y, r.x + r.w, r.y + r.h, hov ? 0xff1f3042 : 0xff182534);
                    g.fill(r.x, r.y, r.x + 3, r.y + r.h, p.armed() ? 0xfff59e0b : 0xff38bdf8);
                    g.fill(r.x, r.y + r.h - 1, r.x + r.w, r.y + r.h, 0xff253547);

                    int titleMax = Math.max(40, r.actX - (r.x + 10));
                    String title = (p.armed() ? "⚔ " : "") + p.name();
                    g.drawString(font, UiKit.ellipsis(font, title, titleMax), r.x + 8, r.y + 5, 0xfff8fafc, false);

                    String meta = modeLabel(p.mode()) + " · " + p.copies() + "×" + p.size() + "人"
                            + (p.mount() != null ? " · " + tr("mount.button") : "")
                            + (p.armed() ? " · " + tr("jurisdiction.force_armed") : "");
                    g.drawString(font, UiKit.ellipsis(font, meta, titleMax), r.x + 8, r.y + 19, 0xff94a3b8, false);

                    boolean actHov = inRect(mouseX, mouseY, r.actX, r.actY, r.actW, r.actH);
                    int actBg = isSaveMode()
                            ? (actHov ? 0xff334e68 : 0xff23364a)
                            : (actHov ? 0xff4a3b18 : 0xff342a13);
                    int actFg = isSaveMode() ? 0xff93c5fd : 0xfffde68a;
                    g.fill(r.actX, r.actY, r.actX + r.actW, r.actY + r.actH, actBg);
                    String actLbl = tr(isSaveMode() ? "preset.overwrite_btn" : "preset.apply_btn");
                    g.drawString(font, actLbl, r.actX + (r.actW - font.width(actLbl)) / 2, r.actY + 4, actFg, false);

                    boolean delHov = inRect(mouseX, mouseY, r.delX, r.delY, r.delW, r.delH);
                    g.fill(r.delX, r.delY, r.delX + r.delW, r.delY + r.delH, delHov ? 0xff5a2632 : 0xff2c1f29);
                    g.drawString(font, "×", r.delX + (r.delW - font.width("×")) / 2, r.delY + 4, 0xfffca5a5, false);
                }
            }
        } finally {
            g.disableScissor();
        }

        int maxScroll = Math.max(0, contentHeight - listH);
        if (maxScroll > 0) {
            int trackH = Math.max(10, listH - 4);
            int thumbH = Math.max(16, (int) ((long) trackH * listH / Math.max(1, contentHeight)));
            int thumbY = listY + 2 + (int) ((long) (trackH - thumbH) * scrollOffset / maxScroll);
            g.fill(listX + listW - 3, thumbY, listX + listW - 1, thumbY + thumbH, 0xbbf59e0b);
        }

        if (!notice.isEmpty() && System.currentTimeMillis() < noticeUntilMs) {
            g.drawString(font, UiKit.ellipsis(font, notice, listW), listX, listY + listH + 4, noticeColor, false);
        } else {
            String tip = tr(isSaveMode() ? "preset.footer_save_tip" : "preset.footer_load_tip");
            g.drawString(font, UiKit.ellipsis(font, tip, listW), listX, listY + listH + 4, 0xff64748b, false);
        }
    }
}
