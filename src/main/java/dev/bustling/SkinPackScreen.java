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
    private static final int PAD = 6;
    private static final int LIST_TOP = 42;
    private static final int ROW_PITCH = 22;
    private static final int PNG_TOP = LIST_TOP + ROW_PITCH;
    private final EditScreen parent;
    private final String groupId;
    private final PackPreview preview = new PackPreview();
    private List<ClientSkinPacks.Listing> rows = List.of();
    private int offset;
    private int visibleRows;
    private int revision;
    private boolean folderUnavailable;

    SkinPackScreen(EditScreen parent, String groupId) {
        super(tr("skin_pack.title"));
        this.parent = parent;
        this.groupId = groupId;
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
        visibleRows = Math.max(1, (panelH - PNG_TOP - 28) / ROW_PITCH);
        UiButton ysm = new UiButton(px(PAD), py(LIST_TOP), panelW - 2 * PAD, 18,
                tr("ysm_pack.title"), UiIcons.ACT_FOLDER, UiButton.Style.BUTTON,
                () -> Minecraft.getInstance().setScreen(new YsmPackScreen(this, parent, groupId, "")));
        ysm.accent(accent).tip(tr("ysm_pack.open_tip"));
        ysm.lock(!YsmSupport.available(), tr("ysm_pack.unavailable"));
        addRenderableWidget(ysm);
        offset = ForgeJdk.clamp(offset, 0, maxOffset());
        var emitter = EditTool.selected();
        var font = Minecraft.getInstance().font;
        for (int i = 0; i < visibleRows && i + offset < rows.size(); i++) {
            ClientSkinPacks.Listing row = rows.get(i + offset);
            String source = tr(row.source().label);
            long added = emitter == null || emitter.mobs == null ? 0 : emitter.mobs.stream()
                    .filter(weight -> weight != null && row.rowId().equals(weight.id)).count();
            String suffix = added == 0 ? "" : "  ×" + added;
            String details = tr("skin_pack.entry", "", source, row.count()) + suffix;
            String name = UiKit.ellipsis(font, row.name(), Math.max(0, panelW - 42 - font.width(details)));
            String label = tr("skin_pack.entry", name, source, row.count()) + suffix;
            UiButton button = new UiButton(px(PAD), py(PNG_TOP + i * ROW_PITCH), panelW - 2 * PAD, 18,
                    label, UiIcons.APPEARANCE_SKIN, UiButton.Style.BUTTON, () -> addPack(row));
            button.accent(accent).tip(tr("skin_pack.add_tip"));
            addRenderableWidget(button);
        }
        int footer = panelH - 24;
        int buttonWidth = Math.min(100, (panelW - 58 - PAD) / 2);
        addRenderableWidget(new UiButton(px(PAD), py(footer), buttonWidth, 18, tr("skin_pack.open_folder"),
                UiIcons.ACT_FOLDER, UiButton.Style.BUTTON, this::openFolder).accent(accent)
                .tip(tr("skin_pack.open_folder_tip")));
        addRenderableWidget(new UiButton(px(2 * PAD + buttonWidth), py(footer), buttonWidth, 18, tr("skin_pack.reload"),
                UiIcons.ACT_RESET, UiButton.Style.BUTTON, ClientSkinPacks::reload).accent(accent)
                .tip(tr("skin_pack.reload_tip")));
        UiButton up = arrow(UiIcons.NAV_LEFT, panelW - 46, footer, -visibleRows);
        UiButton down = arrow(UiIcons.NAV_RIGHT, panelW - 24, footer, visibleRows);
        up.lock(offset == 0, "");
        down.lock(offset == maxOffset(), "");
    }

    private void openFolder() {
        try {
            var folder = Files.createDirectories(SkinPackFiles.root());
            Util.getPlatform().openFile(folder.toFile());
            folderUnavailable = false;
        } catch (IOException | RuntimeException error) {
            folderUnavailable = true;
            Bustling.LOGGER.warn("Could not open the local skin pack folder", error);
        }
    }

    private UiButton arrow(int icon, int x, int y, int step) {
        return addRenderableWidget(new UiButton(px(x), py(y), 18, 18, "", icon,
                UiButton.Style.BUTTON, () -> scroll(step)).accent(accent));
    }

    private int maxOffset() {
        return Math.max(0, rows.size() - visibleRows);
    }

    private void scroll(int step) {
        int target = ForgeJdk.clamp(offset + step, 0, maxOffset());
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
        CrowdData.Emitter group = EditTool.selected();
        if (group == null || !groupId.equals(group.id) || AppearanceModes.isWhite(group)) return;
        String id = row.rowId();
        if (ClientSkinPacks.listing(id) == null) return;
        if (ObjectEntries.append(group, id, "", row.name())) {
            ObjectEntries.finishAdding(group, 1);
            Minecraft.getInstance().setScreen(parent);
        }
    }

    @Override public void tick() {
        super.tick();
        if (revision != ClientSkinPacks.revision()) rebuild();
    }

    @Override public boolean mouseScrolled(double x, double y, double dy) {
        if (x >= left && x < left + panelW && y >= py(PNG_TOP) && y < py(panelH - 26)) {
            scroll(-(int) Math.signum(dy));
            return true;
        }
        return super.mouseScrolled(x, y, dy);
    }

    @Override protected void drawContent(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        String status = tr(folderUnavailable ? "skin_pack.folder_unavailable"
                : ClientSkinPacks.loading() ? "skin_pack.loading"
                : rows.isEmpty() ? "skin_pack.empty" : "skin_pack.select");
        UiKit.text(gg, UiKit.ellipsis(Minecraft.getInstance().font, status, panelW - 2 * PAD),
                px(PAD), py(27), UiTheme.muted);
    }

    @Override protected void drawTooltips(GuiGraphics g, int mouseX, int mouseY) {
        ClientSkinPacks.Listing row = null;
        if (mouseX >= px(PAD) && mouseX < px(panelW - PAD)) {
            int y = mouseY - py(LIST_TOP);
            if (y >= 0 && y % ROW_PITCH < 18) {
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
