package dev.bustling;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * Squad Preset Library (Load & Save modes).
 * G1: hides Reset Filter unless searching/filtering.
 * Intuitive selection + double-click open/overwrite + Delete key removal + right-click create/row menu.
 */
final class SquadPresetScreen extends UiScreen {
    private static final int ROW_H = 34;
    private static final int ROW_GAP = 4;
    private static final long DOUBLE_CLICK_MS = 350L;

    final Screen parent;
    final CrowdData.Emitter target;
    final CrowdTeams.Team savingTeam;
    final String defaultName;
    final Runnable onChanged;

    EditBox nameBox;
    EditBox searchBox;
    UiButton saveBtn;
    UiButton filterBtn;
    UiButton resetFilterBtn;

    int filterMode; // 0 = all, 1 = armed, 2 = unarmed
    int listX, listY, listW, listH;
    int scrollOffset, contentHeight;

    final List<RowRect> rows = new ArrayList<>();
    String selectedPresetId;
    String lastClickedId;
    long lastClickMs;

    String notice = "";
    int noticeColor = 0x62C88E;
    long noticeUntilMs;

    ContextMenu ctxMenu;

    record ContextAction(String label, int icon, boolean danger, Runnable run) {}

    record ContextMenu(int x, int y, int w, int rowH, List<ContextAction> actions) {
        int height() { return actions.size() * rowH + 4; }
    }

    static record RowRect(
            SquadPresets.Preset preset,
            int x, int y, int w, int h,
            int actX, int actY, int actW, int actH) {}

    private SquadPresetScreen(Screen parent, CrowdData.Emitter target, CrowdTeams.Team savingTeam,
                              String defaultName, Runnable onChanged) {
        super(Texts.tr(savingTeam != null ? "preset.title_save" : "preset.title_load"));
        this.parent = parent;
        this.target = target;
        this.savingTeam = savingTeam;
        this.defaultName = defaultName == null ? "" : defaultName;
        this.onChanged = onChanged;
    }

    static SquadPresetScreen openLoad(Screen parent, CrowdData.Emitter target, Runnable onChanged) {
        return new SquadPresetScreen(parent, target, null, "", onChanged);
    }

    static SquadPresetScreen openSave(Screen parent, CrowdData.Emitter target, CrowdTeams.Team team,
                                      String defaultName, Runnable onChanged) {
        return new SquadPresetScreen(parent, target, team, defaultName, onChanged);
    }

    boolean isSaveMode() { return this.savingTeam != null; }
    boolean hasContextMenu() { return this.ctxMenu != null; }

    @Override protected Screen parentScreen() { return this.parent; }
    @Override protected int nominalWidth() { return 352; }
    @Override protected int nominalHeight() { return 256; }
    @Override protected int accentColor() { return 0xF59E0B; }
    @Override protected int titleIcon() { return UiIcons.EQUIPMENT; }
    @Override protected boolean showReset() { return false; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected String backgroundMode() { return "edit"; }

    @Override protected void buildWidgets() {
        this.ctxMenu = null;
        UiRect area = this.bodyRect;
        int y = area.y();
        this.nameBox = null;
        this.saveBtn = null;

        if (this.isSaveMode()) {
            int saveW = 68;
            int boxY = y + 12;
            int boxW = Math.max(60, area.w() - saveW - UiMetrics.GAP_TIGHT);
            this.nameBox = addRenderableWidget(new DeskInput(this.font, area.x(), boxY, boxW, UiMetrics.ROW_H_COMPACT,
                    Component.literal(Texts.tr("preset.name_label"))));
            this.nameBox.setMaxLength(32);
            this.nameBox.setHint(Component.literal(Texts.tr("preset.name_hint")));
            this.nameBox.setValue(SquadPresets.cleanName(this.defaultName));
            Desk.fieldAt(this.nameBox, area.x(), boxY, boxW, UiMetrics.ROW_H_COMPACT, true);

            this.saveBtn = addRenderableWidget(new UiButton(area.right() - saveW, boxY, saveW, UiMetrics.ROW_H_COMPACT,
                    Texts.tr("preset.save_btn"), UiIcons.UI_CHECK, UiButton.Style.BUTTON, this::doSave)
                    .accent(Desk.sea()));
            y = boxY + UiMetrics.ROW_H_COMPACT + UiMetrics.GAP;
        }

        // Search & Filter bar (G1: Reset Filter only appears when actively searching/filtering!)
        int filterW = 54;
        int resetW = UiMetrics.ROW_H_COMPACT;
        int searchW = Math.max(60, area.w() - filterW - resetW - UiMetrics.GAP_TIGHT * 2);
        this.searchBox = addRenderableWidget(new DeskInput(this.font, area.x(), y, searchW, UiMetrics.ROW_H_COMPACT,
                Component.literal(Desk.tr("search"))));
        this.searchBox.setMaxLength(40);
        this.searchBox.setResponder(s -> {
            this.scrollOffset = 0;
            this.rebuildRows();
        });
        Desk.fieldAt(this.searchBox, area.x(), y, searchW, UiMetrics.ROW_H_COMPACT, true);

        this.filterBtn = addRenderableWidget(new UiButton(area.right() - filterW, y, filterW, UiMetrics.ROW_H_COMPACT,
                filterLabel(), -1, UiButton.Style.BUTTON, this::cycleFilter).accent(Desk.sea()));

        this.resetFilterBtn = addRenderableWidget(new UiButton(this.filterBtn.getX() - resetW - UiMetrics.GAP_TIGHT, y, resetW, UiMetrics.ROW_H_COMPACT,
                "×", -1, UiButton.Style.BUTTON, this::resetFilters)
                .accent(Desk.error()).tip(Desk.tr("reset_filter")));

        y += UiMetrics.ROW_H_COMPACT + UiMetrics.GAP;
        this.listX = area.x();
        this.listY = y + 11;
        this.listW = area.w();
        this.listH = Math.max(48, area.bottom() - this.listY - 14);
        this.rebuildRows();
        if (this.nameBox != null) this.setInitialFocus(this.nameBox);
    }

    private String filterLabel() {
        return switch (this.filterMode) {
            case 1 -> Desk.tr("arm");
            case 2 -> Desk.tr("civil");
            default -> Desk.tr("everything");
        };
    }

    private boolean isFiltered() {
        boolean hasQuery = this.searchBox != null && !this.searchBox.getValue().isBlank();
        return hasQuery || this.filterMode != 0;
    }

    private void syncFilterControls() {
        if (this.filterBtn != null) this.filterBtn.setLabel(filterLabel());
        if (this.resetFilterBtn != null && this.searchBox != null) {
            boolean active = isFiltered();
            this.resetFilterBtn.visible = active;
            int rightEdge = active ? this.resetFilterBtn.getX() - UiMetrics.GAP_TIGHT : this.filterBtn.getX() - UiMetrics.GAP_TIGHT;
            int sw = Math.max(40, rightEdge - this.bodyRect.x());
            Desk.fieldAt(this.searchBox, this.bodyRect.x(), this.filterBtn.getY(), sw, UiMetrics.ROW_H_COMPACT, true);
        }
    }

    private void cycleFilter() {
        this.filterMode = (this.filterMode + 1) % 3;
        this.scrollOffset = 0;
        ToolSounds.step(true);
        this.rebuildRows();
    }

    private void resetFilters() {
        this.filterMode = 0;
        if (this.searchBox != null) this.searchBox.setValue("");
        this.scrollOffset = 0;
        ToolSounds.step(false);
        this.rebuildRows();
    }

    private void showNotice(String text, int color) {
        this.notice = text == null ? "" : text;
        this.noticeColor = color;
        this.noticeUntilMs = System.currentTimeMillis() + 3000L;
    }

    private void doSave() {
        if (!this.isSaveMode() || this.target == null || this.savingTeam == null) return;
        String name = this.nameBox != null ? this.nameBox.getValue() : this.defaultName;
        SquadPresets.Preset saved = SquadPresets.capture(name, this.target, this.savingTeam);
        if (saved == null) {
            ToolSounds.remove();
            this.showNotice(Texts.tr("preset.limit_reached"), Desk.error());
        } else {
            this.selectedPresetId = saved.id();
            ToolSounds.commit();
            if (this.onChanged != null) this.onChanged.run();
            this.showNotice(Texts.tr("preset.saved_ok", saved.name()), Desk.green());
            this.rebuildRows();
        }
    }

    private void doApply(SquadPresets.Preset preset) {
        if (preset == null || this.target == null || !ClientCrowdStore.planningReady()) return;
        if (SquadPresets.applyTo(preset, this.target)) {
            CrowdPresence.markInteractiveEdit();
            CrowdData.save();
            WorldSystem.invalidate();
            ToolSounds.commit();
            if (this.onChanged != null) this.onChanged.run();
            if (this.minecraft != null) this.minecraft.setScreen(this.parent);
        } else {
            ToolSounds.remove();
            this.showNotice(Texts.tr("preset.apply_full"), Desk.error());
        }
    }

    private void doOverwrite(SquadPresets.Preset preset) {
        if (!this.isSaveMode() || preset == null) return;
        if (this.nameBox != null) this.nameBox.setValue(preset.name());
        this.doSave();
    }

    private void openEditor(SquadPresets.Preset preset) {
        if (preset == null || this.minecraft == null) return;
        ToolSounds.gear();
        this.minecraft.setScreen(SquadCardScreen.forPreset(this, preset.id(), this.isSaveMode() ? null : this.target, this::rebuildRows));
    }

    private void createBlankPreset() {
        SquadPresets.Preset created = SquadPresets.createBlank("");
        if (created == null) {
            ToolSounds.step(false);
            this.showNotice(Texts.tr("preset.limit_reached"), Desk.error());
            return;
        }
        this.selectedPresetId = created.id();
        ToolSounds.commit();
        this.showNotice(Texts.tr("preset.created_blank", created.name()), Desk.green());
        this.rebuildRows();
        if (this.minecraft != null) {
            this.minecraft.setScreen(SquadCardScreen.forPreset(this, created.id(), this.isSaveMode() ? null : this.target, this::rebuildRows));
        }
    }

    private void doDelete(SquadPresets.Preset preset) {
        if (preset == null) return;
        if (SquadPresets.delete(preset.id())) {
            if (preset.id().equals(this.selectedPresetId)) this.selectedPresetId = null;
            ToolSounds.deleted();
            this.showNotice(Texts.tr("preset.deleted_ok", preset.name()), Desk.error());
            this.rebuildRows();
        }
    }

    private static boolean isArmedPreset(SquadPresets.Preset p) {
        if (p == null) return false;
        if (p.equipment() != null) return true;
        if (p.mobs() != null) {
            for (SquadPresets.MobSpec m : p.mobs()) {
                if (m.equipment() != null) return true;
            }
        }
        return false;
    }

    private List<SquadPresets.Preset> filteredPresets() {
        String q = this.searchBox == null ? "" : this.searchBox.getValue().trim().toLowerCase(Locale.ROOT);
        List<SquadPresets.Preset> out = new ArrayList<>();
        for (SquadPresets.Preset p : SquadPresets.list()) {
            boolean armed = isArmedPreset(p);
            if (this.filterMode == 1 && !armed) continue;
            if (this.filterMode == 2 && armed) continue;
            if (!q.isEmpty() && !p.name().toLowerCase(Locale.ROOT).contains(q)) continue;
            out.add(p);
        }
        return out;
    }

    void rebuildRows() {
        this.syncFilterControls();
        this.rows.clear();
        List<SquadPresets.Preset> list = this.filteredPresets();
        int listPad = UiMetrics.GAP_TIGHT;
        this.contentHeight = Math.max(1, list.size() * (ROW_H + ROW_GAP) - (list.isEmpty() ? 0 : ROW_GAP) + listPad * 2);
        int maxScroll = Math.max(0, this.contentHeight - this.listH);
        this.scrollOffset = Compat1201.clamp(this.scrollOffset, 0, maxScroll);

        int y = this.listY + listPad - this.scrollOffset;
        int actW = 44;
        boolean selectedStillExists = false;
        for (SquadPresets.Preset p : list) {
            if (p.id().equals(this.selectedPresetId)) selectedStillExists = true;
            if (y + ROW_H >= this.listY && y <= this.listY + this.listH) {
                int rx = this.listX + listPad;
                int rw = this.listW - listPad - (UiMetrics.SCROLLBAR_W + UiMetrics.SCROLLBAR_GAP + listPad);
                int actX = rx + rw - actW - UiMetrics.PAD_COMPACT;
                int actY = y + (ROW_H - UiMetrics.ROW_H_COMPACT) / 2;
                this.rows.add(new RowRect(p, rx, y, rw, ROW_H, actX, actY, actW, UiMetrics.ROW_H_COMPACT));
            }
            y += ROW_H + ROW_GAP;
        }
        if (!selectedStillExists) {
            this.selectedPresetId = list.isEmpty() ? null : Compat1201.first(list).id();
        }
    }

    private SquadPresets.Preset selectedPreset() {
        return this.selectedPresetId == null ? null : SquadPresets.findById(this.selectedPresetId);
    }

    private RowRect rowAt(double mx, double my) {
        if (!Desk.hit(mx, my, this.listX, this.listY, this.listW, this.listH)) return null;
        for (RowRect r : this.rows) {
            if (Desk.hit(mx, my, r.x(), r.y(), r.w(), r.h())) return r;
        }
        return null;
    }

    private void openRowMenu(SquadPresets.Preset preset, int mx, int my) {
        List<ContextAction> acts = new ArrayList<>();
        if (this.isSaveMode()) {
            acts.add(new ContextAction(Texts.tr("preset.overwrite_btn"), UiIcons.UI_CHECK, false, () -> this.doOverwrite(preset)));
        } else if (this.target != null) {
            acts.add(new ContextAction(Texts.tr("preset.apply_btn"), UiIcons.UI_CHECK, false, () -> this.doApply(preset)));
        }
        acts.add(new ContextAction(Texts.tr("jurisdiction.ctx_edit_preset"), UiIcons.MODE_WALK, false, () -> this.openEditor(preset)));
        acts.add(new ContextAction(Texts.tr("jurisdiction.ctx_delete_preset"), UiIcons.MODE_DELETE, true, () -> this.doDelete(preset)));
        this.showContextMenu(acts, mx, my);
    }

    private void openEmptyMenu(int mx, int my) {
        List<ContextAction> acts = List.of(
                new ContextAction(Texts.tr("preset.ctx_create_blank"), UiIcons.ACT_PLUS, false, this::createBlankPreset));
        this.showContextMenu(acts, mx, my);
    }

    private void showContextMenu(List<ContextAction> acts, int mx, int my) {
        if (acts.isEmpty()) return;
        int rowH = 16;
        int maxW = 94;
        for (ContextAction a : acts) maxW = Math.max(maxW, Desk.fw(a.label()) + 28);
        int totalH = acts.size() * rowH + 4;
        int x = Compat1201.clamp(mx, 4, Math.max(4, this.width - maxW - 4));
        int y = Compat1201.clamp(my, 4, Math.max(4, this.height - totalH - 4));
        this.ctxMenu = new ContextMenu(x, y, maxW, rowH, List.copyOf(acts));
        ToolSounds.step(true);
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE && this.ctxMenu != null) {
            this.ctxMenu = null;
            return true;
        }
        if (this.nameBox != null && this.nameBox.isFocused()) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                this.doSave();
                return true;
            }
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                this.nameBox.setFocused(false);
                this.setFocused(null);
                return true;
            }
            this.nameBox.keyPressed(key, scan, modifiers);
            return true;
        }
        if (this.searchBox != null && this.searchBox.isFocused()) {
            if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                this.searchBox.setFocused(false);
                this.setFocused(null);
                return true;
            }
            this.searchBox.keyPressed(key, scan, modifiers);
            return true;
        }
        if (key == GLFW.GLFW_KEY_DELETE) {
            SquadPresets.Preset sel = this.selectedPreset();
            if (sel != null) {
                this.ctxMenu = null;
                this.doDelete(sel);
                return true;
            }
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public boolean mouseScrolled(double mx, double my, double dy) {
        if (this.ctxMenu != null) {
            this.ctxMenu = null;
            return true;
        }
        if (dy != 0 && Desk.hit(mx, my, this.listX, this.listY, this.listW, this.listH)) {
            int maxScroll = Math.max(0, this.contentHeight - this.listH);
            if (maxScroll > 0) {
                this.scrollOffset = Compat1201.clamp(this.scrollOffset - (int) Math.round(dy * 20.0), 0, maxScroll);
                this.rebuildRows();
                return true;
            }
        }
        return super.mouseScrolled(mx, my, dy);
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (this.ctxMenu != null) {
            ContextMenu menu = this.ctxMenu;
            this.ctxMenu = null;
            if (button == 0 && Desk.hit(mx, my, menu.x(), menu.y(), menu.w(), menu.height())) {
                int idx = (int) Math.floor((my - menu.y() - 2) / menu.rowH());
                if (idx >= 0 && idx < menu.actions().size()) {
                    menu.actions().get(idx).run().run();
                }
                return true;
            }
            if (button == 0) return true;
        }

        if (button == 0 && this.nameBox != null
                && Desk.hit(mx, my, this.nameBox.getX() - 5, this.nameBox.getY() - 4, this.nameBox.getWidth() + 10, 17)) {
            return super.mouseClicked(Compat1201.clamp(mx, this.nameBox.getX(), this.nameBox.getX() + this.nameBox.getWidth() - 1),
                    this.nameBox.getY() + 4, button);
        }
        if (button == 0 && this.searchBox != null
                && Desk.hit(mx, my, this.searchBox.getX() - 5, this.searchBox.getY() - 4, this.searchBox.getWidth() + 10, 17)) {
            return super.mouseClicked(Compat1201.clamp(mx, this.searchBox.getX(), this.searchBox.getX() + this.searchBox.getWidth() - 1),
                    this.searchBox.getY() + 4, button);
        }

        if (super.mouseClicked(mx, my, button)) return true;

        if (Desk.hit(mx, my, this.listX, this.listY, this.listW, this.listH)) {
            RowRect hit = this.rowAt(mx, my);
            if (button == 1) {
                this.setFocused(null);
                if (hit != null) {
                    this.selectedPresetId = hit.preset().id();
                    this.openRowMenu(hit.preset(), (int) mx, (int) my);
                } else {
                    this.openEmptyMenu((int) mx, (int) my);
                }
                return true;
            }
            if (button == 0 && hit != null) {
                SquadPresets.Preset p = hit.preset();
                this.selectedPresetId = p.id();
                if (Desk.hit(mx, my, hit.actX(), hit.actY(), hit.actW(), hit.actH())) {
                    if (this.isSaveMode()) this.doOverwrite(p);
                    else this.doApply(p);
                    return true;
                }
                if (this.isSaveMode() && this.nameBox != null) {
                    this.nameBox.setValue(p.name());
                }
                long now = System.currentTimeMillis();
                if (p.id().equals(this.lastClickedId) && now - this.lastClickMs <= DOUBLE_CLICK_MS) {
                    this.lastClickMs = 0L;
                    if (this.isSaveMode()) this.doOverwrite(p);
                    else this.openEditor(p);
                    return true;
                }
                this.lastClickedId = p.id();
                this.lastClickMs = now;
                ToolSounds.step(true);
                return true;
            }
        }
        return false;
    }

    @Override protected void drawContent(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        this.syncFilterControls();
        if (this.isSaveMode() && this.nameBox != null) {
            PanelSkin.text(gg, Texts.tr("preset.name_label"), this.bodyRect.x(), this.bodyRect.y() + 2, Desk.soft());
            Desk.input(gg, this.nameBox, 16);
        }
        if (this.searchBox != null) {
            Desk.input(gg, this.searchBox, 16);
            if (!this.searchBox.isFocused() && this.searchBox.getValue().isEmpty()) {
                PanelSkin.text(gg, Desk.tr("search"), this.searchBox.getX() + 2, this.searchBox.getY(), Desk.soft());
            }
        }

        // List header
        int total = SquadPresets.list().size();
        String hdr = this.isSaveMode()
                ? Texts.tr("preset.list_header_save", total, 64)
                : Texts.tr("preset.list_header_load", targetName(), total);
        PanelSkin.text(gg, Desk.cut(hdr, this.listW - 4), this.listX + 2, this.listY - 10, Desk.soft());

        // List container
        Desk.card(gg, this.listX, this.listY, this.listW, this.listH);
        if (this.rows.isEmpty()) {
            String msg = total == 0 ? Desk.tr("no_presets") : Desk.tr("no_match");
            PanelSkin.textCenter(gg, Desk.cut(msg, this.listW - 12),
                    this.listX + this.listW / 2, this.listY + this.listH / 2 - 4, Desk.soft());
        } else {
            gg.flush();
            gg.enableScissor(this.listX + 1, this.listY + 1, this.listX + this.listW - 1, this.listY + this.listH - 1);
            try {
                for (RowRect r : this.rows) {
                    SquadPresets.Preset p = r.preset();
                    boolean sel = p.id().equals(this.selectedPresetId);
                    boolean hov = this.ctxMenu == null && Desk.hit(mouseX, mouseY, r.x(), r.y(), r.w(), r.h());
                    boolean armed = isArmedPreset(p);
                    int stripAccent = armed ? Desk.brass() : Desk.sea();
                    Desk.strip(gg, r.x(), r.y(), r.w(), r.h(), stripAccent, hov, sel);

                    // Mini formation diagram on left
                    Desk.diagram(gg, r.x() + 6, r.y() + 4, 24, 26, p.mode(), p.size(), p.spacing() == null ? 1.0 : p.spacing(), false);

                    int tx = r.x() + 35;
                    int maxNameW = Math.max(24, r.actX() - tx - 6);
                    PanelSkin.lettering(gg, Desk.cut(p.name(), maxNameW), tx, r.y() + 6, Desk.ink(), true);
                    String sub = JurisdictionScreen.modeLabelPublic(p.mode())
                            + " · " + p.copies() + "×" + p.size()
                            + " (" + (p.mobs() == null ? 0 : p.mobs().size()) + ")";
                    PanelSkin.text(gg, Desk.cut(sub, maxNameW), tx, r.y() + 19, Desk.soft());

                    // Single clean action button (Apply or Overwrite)
                    boolean actHov = hov && Desk.hit(mouseX, mouseY, r.actX(), r.actY(), r.actW(), r.actH());
                    String actLbl = Texts.tr(this.isSaveMode() ? "preset.overwrite_btn" : "preset.apply_btn");
                    int actCol = this.isSaveMode() ? Desk.brass() : Desk.sea();
                    PanelSkin.fill(gg, r.actX(), r.actY(), r.actW(), r.actH(),
                            actHov ? UiTheme.mix(Desk.bed(), actCol, 0.36) : UiTheme.mix(Desk.bed(), actCol, 0.18));
                    PanelSkin.edge(gg, r.actX(), r.actY(), r.actW(), r.actH(), actCol);
                    PanelSkin.textCenter(gg, actLbl, r.actX() + r.actW() / 2, r.actY() + 4, actHov ? 0xFFFFFF : actCol);
                }
            } finally {
                gg.disableScissor();
            }
            Desk.scroll(gg, this.listX + this.listW - 4, this.listY + 4, this.listH - 8, this.contentHeight, this.scrollOffset);
        }

        // Dedicated non-overlapping footer notice/hint line
        int fy = this.listY + this.listH + 4;
        boolean hasNotice = !this.notice.isBlank() && System.currentTimeMillis() < this.noticeUntilMs;
        String hint = hasNotice ? this.notice : Texts.tr("preset.status_hint");
        PanelSkin.text(gg, Desk.cut(hint, this.listW - 4), this.listX + 2, fy, hasNotice ? this.noticeColor : Desk.soft());
    }

    @Override protected void drawOverlay(GuiGraphics gg, int mouseX, int mouseY) {
        if (this.ctxMenu == null) return;
        ContextMenu m = this.ctxMenu;
        gg.flush();
        gg.pose().pushPose();
        try {
            gg.pose().translate(0.0f, 0.0f, 385.0f);
            PanelSkin.fill(gg, m.x() + 2, m.y() + 3, m.w(), m.height(), 0x101C25);
            Desk.card(gg, m.x(), m.y(), m.w(), m.height());
            for (int i = 0; i < m.actions().size(); i++) {
                ContextAction act = m.actions().get(i);
                int ry = m.y() + 2 + i * m.rowH();
                boolean hov = Desk.hit(mouseX, mouseY, m.x() + 2, ry, m.w() - 4, m.rowH());
                if (hov) {
                    PanelSkin.fill(gg, m.x() + 2, ry, m.w() - 4, m.rowH(),
                            UiTheme.mix(Desk.bed(), act.danger() ? Desk.error() : Desk.sea(), 0.24));
                }
                if (act.danger() && i > 0) {
                    PanelSkin.fill(gg, m.x() + 4, ry, m.w() - 8, 1, Desk.rim());
                }
                if (act.icon() >= 0) {
                    PanelSkin.glyph(gg, act.icon(), m.x() + 5, ry + 2, 12, 0);
                }
                PanelSkin.text(gg, Desk.cut(act.label(), m.w() - 24),
                        m.x() + 20, ry + 4, act.danger() ? Desk.error() : Desk.ink());
            }
        } finally {
            gg.pose().popPose();
        }
    }

    private String targetName() {
        if (this.target == null) return "";
        if (JurisdictionZones.isJurisdiction(this.target)) return Texts.tr("preset.target_district");
        return Texts.tr(this.target.isLine() ? "jurisdiction.layout_path" : "jurisdiction.layout_area");
    }
}
