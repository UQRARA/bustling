package dev.bustling;

import static dev.bustling.Texts.tr;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

final class YsmPackScreen extends UiScreen {
    private static final int ROW_H = 18;
    private static final int ROW_PITCH = 21;
    private static final long DOUBLE_CLICK_MS = 350;

    private final Screen parent;
    private final Screen editor;
    private final String groupId;
    private final String prefix;
    private final java.util.function.BiConsumer<String, String> customPick;
    private final Map<Entry, UiButton> rowButtons = new LinkedHashMap<>();
    private final PackPreview preview = new PackPreview();
    private List<Entry> entries = List.of();
    private Entry selected;
    private UiButton addButton;
    private UiRect statusRect = UiRect.EMPTY;
    private UiRect listCard = UiRect.EMPTY;
    private UiRect listInner = UiRect.EMPTY;
    private UiRect footerRule = UiRect.EMPTY;
    private int revision;
    private int offset;
    private int visibleRows;
    private long lastClick;
    private boolean folderUnavailable;

    record Entry(String label, String folder, List<YsmClientModels.Model> models) {}

    YsmPackScreen(Screen parent, Screen editor, String groupId, String prefix) {
        this(parent, editor, groupId, prefix, null);
    }

    YsmPackScreen(Screen parent, Screen editor, String groupId, String prefix,
                  java.util.function.BiConsumer<String, String> customPick) {
        super(tr("ysm_pack.title"));
        this.parent = parent;
        this.editor = editor;
        this.groupId = groupId;
        this.prefix = prefix;
        this.customPick = customPick;
    }

    @Override protected boolean canReset() { return false; }
    @Override protected int accentColor() { return UiTheme.walk; }
    @Override protected int titleIcon() { return UiIcons.APPEARANCE_SKIN; }
    @Override protected String backgroundMode() { return "edit"; }
    @Override protected Screen parentScreen() { return parent; }

    static List<Entry> entries(List<YsmClientModels.Model> catalog, String prefix) {
        Map<String, List<YsmClientModels.Model>> folders = new LinkedHashMap<>();
        List<Entry> models = new ArrayList<>();
        for (var model : catalog) {
            if (!model.id().startsWith(prefix)) continue;
            String local = model.id().substring(prefix.length());
            int slash = local.indexOf('/');
            if (slash < 0) {
                models.add(new Entry(model.listing().name(), null, List.of(model)));
            } else {
                String folder = local.substring(0, slash);
                folders.computeIfAbsent(folder, key -> new ArrayList<>()).add(model);
            }
        }
        List<Entry> rows = new ArrayList<>(folders.size() + models.size());
        folders.forEach((folder, children) ->
                rows.add(new Entry(folder, prefix + folder + "/", List.copyOf(children))));
        rows.addAll(models);
        return rows;
    }

    @Override protected void buildWidgets() {
        revision = YsmClientModels.revision();
        entries = entries(YsmClientModels.models(), prefix);
        if (selected != null && !entries.contains(selected)) selected = null;

        UiRect area = bodyRect;
        statusRect = area.topSlice(13);
        area = area.trimTop(13, 4);

        UiRect footerBar = area.bottomSlice(UiMetrics.ROW_H);
        area = area.trimBottom(UiMetrics.ROW_H, 4);
        footerRule = area.bottomSlice(2);
        listCard = area.trimBottom(2, 4);
        listInner = listCard.inset(5, 4);

        visibleRows = Math.max(1, (listInner.h() + 3) / ROW_PITCH);
        offset = Math.clamp(offset, 0, maxOffset());
        rowButtons.clear();
        var font = Minecraft.getInstance().font;
        for (int i = 0; i < visibleRows && i + offset < entries.size(); i++) {
            Entry entry = entries.get(i + offset);
            String text = entry.folder() == null ? entry.label()
                    : tr("ysm_pack.folder_row", entry.label(), entry.models().size());
            String label = UiKit.ellipsis(font, text, Math.max(0, listInner.w() - 28));
            UiButton button = new UiButton(listInner.x(), listInner.y() + ROW_PITCH * i, listInner.w(), ROW_H,
                    label, entry.folder() == null ? UiIcons.APPEARANCE_SKIN : UiIcons.ACT_FOLDER,
                    UiButton.Style.BUTTON, () -> select(entry));
            button.accent(accent);
            button.tip(entry.folder() == null ? entry.models().getFirst().id() : tr("ysm_pack.folder_tip"));
            rowButtons.put(entry, addRenderableWidget(button));
        }

        int navSpan = 18 * 2 + UiMetrics.GAP_TIGHT;
        UiRect actionsArea = footerBar.trimRight(navSpan, UiMetrics.GAP);
        UiRect[] cols = actionsArea.columns(3, UiMetrics.GAP_TIGHT);
        addButton = addRenderableWidget(new UiButton(cols[0].x(), cols[0].y(), cols[0].w(), ROW_H,
                tr("ysm_pack.add"), UiIcons.ACT_PICK, UiButton.Style.BUTTON, this::addSelected).accent(accent));
        addRenderableWidget(new UiButton(cols[1].x(), cols[1].y(), cols[1].w(), ROW_H,
                tr("ysm_pack.open_folder"), UiIcons.ACT_FOLDER, UiButton.Style.BUTTON, this::openFolder).accent(accent)
                .tip(tr("ysm_pack.folder_path")));
        boolean local = Minecraft.getInstance().getSingleplayerServer() != null;
        addRenderableWidget(new UiButton(cols[2].x(), cols[2].y(), cols[2].w(), ROW_H,
                tr("skin_pack.reload"), UiIcons.ACT_RESET, UiButton.Style.BUTTON, YsmClientModels::reloadLocalModels)
                .accent(accent)).lock(!local, tr("ysm_pack.server_reload"));

        UiRect navArea = footerBar.rightSlice(navSpan);
        arrow(UiIcons.NAV_LEFT, navArea.x(), navArea.y(), -visibleRows).lock(offset == 0, "");
        arrow(UiIcons.NAV_RIGHT, navArea.x() + 18 + UiMetrics.GAP_TIGHT, navArea.y(), visibleRows).lock(offset == maxOffset(), "");
        syncSelection();
    }

    private void select(Entry row) {
        long now = Util.getMillis();
        if (row.equals(selected) && now - lastClick <= DOUBLE_CLICK_MS) {
            if (row.folder() != null) {
                Minecraft.getInstance().setScreen(new YsmPackScreen(this, editor, groupId, row.folder(), customPick));
            } else {
                addSelected();
            }
            return;
        }
        selected = row;
        lastClick = now;
        syncSelection();
    }

    private void syncSelection() {
        rowButtons.forEach((row, button) -> button.setSelected(row.equals(selected)));
        addButton.lock(selected == null, tr("ysm_pack.select"));
    }

    private void addSelected() {
        if (selected == null) return;
        if (customPick != null) {
            for (var model : selected.models()) {
                customPick.accept(model.listing().rowId(), model.listing().name());
            }
            Minecraft.getInstance().setScreen(editor);
            return;
        }
        CrowdData.Emitter group = EditTool.selected();
        if (group == null || !groupId.equals(group.id)) return;
        if (YsmClientModels.addModels(group, selected.models())) {
            Minecraft.getInstance().setScreen(editor);
        }
    }

    private void openFolder() {
        try {
            Util.getPlatform().openPath(Files.createDirectories(YsmSupport.customFolder()));
            folderUnavailable = false;
        } catch (IOException | RuntimeException failure) {
            folderUnavailable = true;
            Bustling.LOGGER.warn("Could not open the YSM model folder", failure);
        }
    }

    private int maxOffset() {
        return Math.max(0, entries.size() - visibleRows);
    }

    private UiButton arrow(int icon, int x, int y, int change) {
        return addRenderableWidget(new UiButton(x, y, 18, 18, "", icon, UiButton.Style.BUTTON,
                () -> scroll(change)).accent(accent));
    }

    private void scroll(int change) {
        int next = Math.clamp(offset + change, 0, maxOffset());
        if (next != offset) {
            offset = next;
            rebuild();
        }
    }

    private void rebuild() {
        clearWidgets();
        init();
    }

    @Override public void tick() {
        super.tick();
        if (revision != YsmClientModels.revision()) rebuild();
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (listCard.contains(x, y)) {
            scroll(-(int) Math.signum(dy));
            return true;
        }
        return super.mouseScrolled(x, y, dx, dy);
    }

    @Override protected void drawContent(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        int pageCount = Math.max(1, (entries.size() + visibleRows - 1) / visibleRows);
        int curPage = Math.min(pageCount, offset / visibleRows + 1);
        int badgeW = entries.isEmpty() ? 0
                : UiKit.badge(gg, font, statusRect.right(), statusRect.y() + 1, curPage + "/" + pageCount, accent) + UiMetrics.GAP;
        String status = folderUnavailable ? tr("skin_pack.folder_unavailable")
                : entries.isEmpty() ? tr("ysm_pack.empty")
                : prefix.isEmpty() ? tr("ysm_pack.select") : prefix;
        UiKit.text(gg, UiKit.ellipsis(font, status, Math.max(0, statusRect.w() - badgeW)),
                statusRect.x(), statusRect.y() + 2, UiTheme.muted);
        UiKit.sectionCard(gg, listCard, -1);
        UiKit.rule(gg, footerRule.x(), footerRule.y(), footerRule.w());
    }

    @Override protected void drawTooltips(GuiGraphics g, int mouseX, int mouseY) {
        ClientSkinPacks.Listing row = null;
        if (listInner.contains(mouseX, mouseY)) {
            int y = mouseY - listInner.y();
            if (y >= 0 && y % ROW_PITCH < ROW_H) {
                int index = y / ROW_PITCH;
                if (index < visibleRows && index + offset < entries.size()) row = entries.get(index + offset).models().getFirst().listing();
            }
        }
        if (!preview.draw(g, mouseX, mouseY, row)) super.drawTooltips(g, mouseX, mouseY);
    }

    @Override public void removed() {
        preview.clear();
        super.removed();
    }
}
