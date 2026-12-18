package dev.bustling;

import static dev.bustling.Texts.tr;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

final class SkinPackScreen extends UiScreen {
    private static final int ROW_H = 18;
    private static final int ROW_PITCH = 21;

    private final Screen parent;
    private final String groupId;
    private final java.util.function.BiConsumer<String, String> customPick;
    private final PackPreview preview = new PackPreview();
    private List<ClientSkinPacks.Listing> rows = List.of();
    private UiRect statusRect = UiRect.EMPTY;
    private UiRect listCard = UiRect.EMPTY;
    private UiRect listInner = UiRect.EMPTY;
    private UiRect footerRule = UiRect.EMPTY;
    private int offset;
    private int visibleRows;
    private int revision;
    private boolean folderUnavailable;

    SkinPackScreen(EditScreen parent, String groupId) {
        this(parent, groupId, null);
    }

    SkinPackScreen(Screen parent, String groupId, java.util.function.BiConsumer<String, String> customPick) {
        super(tr("skin_pack.title"));
        this.parent = parent;
        this.groupId = groupId;
        this.customPick = customPick;
        ClientSkinPacks.reload();
    }

    @Override protected int accentColor() { return UiTheme.walk; }
    @Override protected int titleIcon() { return UiIcons.APPEARANCE_SKIN; }
    @Override protected String backgroundMode() { return "edit"; }
    @Override protected Screen parentScreen() { return parent; }
    @Override protected boolean canReset() { return false; }

    @Override protected void buildWidgets() {
        revision = ClientSkinPacks.revision();
        rows = ClientSkinPacks.listings();

        UiRect area = bodyRect;
        statusRect = area.topSlice(13);
        area = area.trimTop(13, 4);

        UiRect footerBar = area.bottomSlice(UiMetrics.ROW_H);
        area = area.trimBottom(UiMetrics.ROW_H, 4);
        footerRule = area.bottomSlice(2);
        listCard = area.trimBottom(2, 4);
        listInner = listCard.inset(5, 4);

        visibleRows = Math.max(1, (listInner.h() - ROW_PITCH + 3) / ROW_PITCH);
        UiButton ysm = new UiButton(listInner.x(), listInner.y(), listInner.w(), ROW_H,
                tr("ysm_pack.title"), UiIcons.ACT_FOLDER, UiButton.Style.BUTTON,
                () -> Minecraft.getInstance().setScreen(new YsmPackScreen(this, parent, groupId, "", customPick)));
        ysm.accent(accent).tip(tr("ysm_pack.open_tip"));
        ysm.lock(!YsmSupport.available(), tr("ysm_pack.unavailable"));
        addRenderableWidget(ysm);

        offset = Math.clamp(offset, 0, maxOffset());
        var emitter = EditTool.selected();
        var font = Minecraft.getInstance().font;
        for (int i = 0; i < visibleRows && i + offset < rows.size(); i++) {
            ClientSkinPacks.Listing row = rows.get(i + offset);
            String source = tr(row.source().label);
            long added = emitter == null || emitter.mobs == null ? 0 : emitter.mobs.stream()
                    .filter(weight -> weight != null && row.rowId().equals(weight.id)).count();
            String suffix = added == 0 ? "" : "  ×" + added;
            String details = tr("skin_pack.entry", "", source, row.count()) + suffix;
            String name = UiKit.ellipsis(font, row.name(), Math.max(0, listInner.w() - 32 - font.width(details)));
            String label = tr("skin_pack.entry", name, source, row.count()) + suffix;
            UiButton button = new UiButton(listInner.x(), listInner.y() + (i + 1) * ROW_PITCH, listInner.w(), ROW_H,
                    label, UiIcons.APPEARANCE_SKIN, UiButton.Style.BUTTON, () -> addPack(row));
            button.accent(accent).tip(tr("skin_pack.add_tip"));
            addRenderableWidget(button);
        }

        int navSpan = 18 * 2 + UiMetrics.GAP_TIGHT;
        UiRect actionsArea = footerBar.trimRight(navSpan, UiMetrics.GAP);
        UiRect[] actionCols = actionsArea.columns(2, UiMetrics.GAP_TIGHT);
        int bw0 = Math.min(104, actionCols[0].w());
        int bw1 = Math.min(104, actionCols[1].w());
        addRenderableWidget(new UiButton(actionCols[0].x(), actionCols[0].y(), bw0, ROW_H, tr("skin_pack.open_folder"),
                UiIcons.ACT_FOLDER, UiButton.Style.BUTTON, this::openFolder).accent(accent)
                .tip(tr("skin_pack.open_folder_tip")));
        addRenderableWidget(new UiButton(actionCols[0].x() + bw0 + UiMetrics.GAP_TIGHT, actionCols[1].y(), bw1, ROW_H,
                tr("skin_pack.reload"), UiIcons.ACT_RESET, UiButton.Style.BUTTON, ClientSkinPacks::reload).accent(accent)
                .tip(tr("skin_pack.reload_tip")));

        UiRect navArea = footerBar.rightSlice(navSpan);
        UiButton up = arrow(UiIcons.NAV_LEFT, navArea.x(), navArea.y(), -visibleRows);
        UiButton down = arrow(UiIcons.NAV_RIGHT, navArea.x() + 18 + UiMetrics.GAP_TIGHT, navArea.y(), visibleRows);
        up.lock(offset == 0, "");
        down.lock(offset == maxOffset(), "");
    }

    private void openFolder() {
        try {
            var folder = Files.createDirectories(SkinPackFiles.root());
            Util.getPlatform().openPath(folder);
            folderUnavailable = false;
        } catch (IOException | RuntimeException error) {
            folderUnavailable = true;
            Bustling.LOGGER.warn("Could not open the local skin pack folder", error);
        }
    }

    private UiButton arrow(int icon, int x, int y, int step) {
        return addRenderableWidget(new UiButton(x, y, 18, 18, "", icon,
                UiButton.Style.BUTTON, () -> scroll(step)).accent(accent));
    }

    private int maxOffset() {
        return Math.max(0, rows.size() - visibleRows);
    }

    private void scroll(int step) {
        int target = Math.clamp(offset + step, 0, maxOffset());
        if (target != offset) {
            offset = target;
            rebuild();
        }
    }

    private void rebuild() {
        clearWidgets();
        init();
    }

    private void addPack(ClientSkinPacks.Listing row) {
        String id = row.rowId();
        if (ClientSkinPacks.listing(id) == null) return;
        if (customPick != null) {
            customPick.accept(id, row.name());
            Minecraft.getInstance().setScreen(parent);
            return;
        }
        CrowdData.Emitter group = EditTool.selected();
        if (group == null || !groupId.equals(group.id) || AppearanceModes.isWhite(group)) return;
        if (ObjectEntries.append(group, id, "", row.name())) {
            ObjectEntries.finishAdding(group, 1);
            Minecraft.getInstance().setScreen(parent);
        }
    }

    @Override public void tick() {
        super.tick();
        if (revision != ClientSkinPacks.revision()) rebuild();
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (listCard.contains(x, y)) {
            scroll(-(int) Math.signum(dy));
            return true;
        }
        return super.mouseScrolled(x, y, dx, dy);
    }

    @Override protected void drawContent(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        int pageCount = Math.max(1, (rows.size() + visibleRows - 1) / visibleRows);
        int curPage = Math.min(pageCount, offset / visibleRows + 1);
        int badgeW = rows.isEmpty() ? 0
                : UiKit.badge(gg, font, statusRect.right(), statusRect.y() + 1, curPage + "/" + pageCount, accent) + UiMetrics.GAP;
        String status = tr(folderUnavailable ? "skin_pack.folder_unavailable"
                : ClientSkinPacks.loading() ? "skin_pack.loading"
                : rows.isEmpty() ? "skin_pack.empty" : "skin_pack.select");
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
                int index = y / ROW_PITCH - 1;
                if (index == -1) row = YsmClientModels.firstListing();
                else if (index < visibleRows && index + offset < rows.size()) row = rows.get(index + offset);
            }
        }
        if (!preview.draw(g, mouseX, mouseY, row)) super.drawTooltips(g, mouseX, mouseY);
    }

    @Override public void removed() {
        preview.clear();
        super.removed();
    }
}
