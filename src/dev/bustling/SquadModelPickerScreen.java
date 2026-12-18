package dev.bustling;

import static dev.bustling.Texts.tr;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import org.lwjgl.glfw.GLFW;

/**
 * Model & Skin Picker for Armed Squads (武装模型与皮肤选择).
 * Supports local/server/example Skin Packs, YSM Models, Steve/Alex defaults, and all Living Entity models.
 * Each item offers one-click Replace (替换) or Add Unit (添加单位) to build homogeneous or mixed squads.
 */
final class SquadModelPickerScreen extends UiScreen {
    private enum Category {
        SKINS(0x34D399),
        DEFAULTS(0x38BDF8),
        MOBS(0xF59E0B);

        final int color;
        Category(int color) { this.color = color; }
    }

    private static final int ROW_H = 26;
    private static final int ROW_GAP = 3;

    private record Entry(String id, String name, String sourceTag, int badgeColor) {}
    private record RowRect(Entry entry, int x, int y, int w, int h,
                           int repX, int repY, int repW, int repH,
                           int addX, int addY, int addW, int addH) {}

    private final Screen parent;
    private final CrowdData.Emitter owner;
    private final int teamIndex;
    private final String squadLabel;
    private final Runnable onChanged;

    private Category activeCategory = Category.SKINS;
    private EditBox searchBox;
    private UiButton tabSkinsBtn, tabDefaultsBtn, tabMobsBtn;
    private UiButton folderBtn, reloadBtn;
    private String searchQuery = "";
    private int listX, listY, listW, listH, scrollOffset, contentHeight;
    private final List<Entry> allEntries = new ArrayList<>();
    private final List<RowRect> rows = new ArrayList<>();
    private int skinRevision, ysmRevision;
    private String notice = "";
    private int noticeColor = 0xff6ee7b7;
    private long noticeUntilMs;

    SquadModelPickerScreen(Screen parent, CrowdData.Emitter owner, int teamIndex, String squadLabel, Runnable onChanged) {
        super(tr("model_picker.title", squadLabel == null || squadLabel.isBlank() ? tr("jurisdiction.squad_generic") : squadLabel));
        this.parent = parent;
        this.owner = owner;
        this.teamIndex = teamIndex;
        this.squadLabel = squadLabel == null ? "" : squadLabel;
        this.onChanged = onChanged;
        ClientSkinPacks.reload();
    }

    @Override protected Screen parentScreen() { return parent; }
    @Override protected int nominalWidth() { return 348; }
    @Override protected int nominalHeight() { return 256; }
    @Override protected int accentColor() { return activeCategory.color; }
    @Override protected int titleIcon() { return UiIcons.APPEARANCE_SKIN; }
    @Override protected boolean showReset() { return false; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected String backgroundMode() { return "edit"; }

    @Override protected void buildWidgets() {
        skinRevision = ClientSkinPacks.revision();
        ysmRevision = YsmClientModels.revision();

        UiRect area = bodyRect;
        int curY = area.y();
        int tabGap = 3;
        int tabW = (area.w() - tabGap * 2) / 3;
        tabSkinsBtn = addRenderableWidget(new UiButton(area.x(), curY, tabW, 17,
                tr("model_picker.tab_skins"), UiIcons.APPEARANCE_SKIN, UiButton.Style.TAB, () -> switchCategory(Category.SKINS))
                .accent(Category.SKINS.color));
        tabDefaultsBtn = addRenderableWidget(new UiButton(area.x() + tabW + tabGap, curY, tabW, 17,
                tr("model_picker.tab_defaults"), UiIcons.STAT_PEOPLE, UiButton.Style.TAB, () -> switchCategory(Category.DEFAULTS))
                .accent(Category.DEFAULTS.color));
        tabMobsBtn = addRenderableWidget(new UiButton(area.x() + (tabW + tabGap) * 2, curY, area.w() - (tabW + tabGap) * 2, 17,
                tr("model_picker.tab_mobs"), UiIcons.ACT_PICK, UiButton.Style.TAB, () -> switchCategory(Category.MOBS))
                .accent(Category.MOBS.color));
        curY += 21;

        searchBox = addRenderableWidget(new EditBox(font, area.x(), curY, area.w(), 15, Component.literal(tr("model_picker.search_hint"))));
        searchBox.setMaxLength(64);
        searchBox.setHint(Component.literal(tr("model_picker.search_hint")));
        searchBox.setValue(searchQuery);
        searchBox.setResponder(v -> {
            searchQuery = v == null ? "" : v.trim();
            scrollOffset = 0;
            rebuildRows();
        });
        curY += 19;

        int footerH = 18;
        listX = area.x();
        listY = curY;
        listW = area.w();
        listH = Math.max(44, area.bottom() - listY - footerH - 6);

        int footY = area.bottom() - footerH;
        int halfW = (area.w() - 4) / 2;
        folderBtn = addRenderableWidget(new UiButton(area.x(), footY, halfW, footerH,
                tr("skin_pack.open_folder"), UiIcons.ACT_FOLDER, UiButton.Style.BUTTON, this::openSkinFolder)
                .accent(Category.SKINS.color));
        reloadBtn = addRenderableWidget(new UiButton(area.x() + halfW + 4, footY, area.w() - halfW - 4, footerH,
                tr("skin_pack.reload"), UiIcons.ACT_RESET, UiButton.Style.BUTTON, this::reloadCatalog)
                .accent(Category.SKINS.color));

        refreshCatalog();
        syncButtons();
        rebuildRows();
    }

    private void switchCategory(Category cat) {
        if (activeCategory == cat) return;
        activeCategory = cat;
        accent = cat.color;
        scrollOffset = 0;
        refreshCatalog();
        syncButtons();
        rebuildRows();
    }

    private void syncButtons() {
        if (tabSkinsBtn != null) tabSkinsBtn.setSelected(activeCategory == Category.SKINS);
        if (tabDefaultsBtn != null) tabDefaultsBtn.setSelected(activeCategory == Category.DEFAULTS);
        if (tabMobsBtn != null) tabMobsBtn.setSelected(activeCategory == Category.MOBS);
        boolean skinTab = activeCategory == Category.SKINS;
        if (folderBtn != null) folderBtn.visible = skinTab;
        if (reloadBtn != null) reloadBtn.visible = skinTab;
    }

    private void openSkinFolder() {
        try {
            var folder = Files.createDirectories(SkinPackFiles.root());
            Util.getPlatform().openPath(folder);
        } catch (IOException | RuntimeException err) {
            showNotice(tr("skin_pack.folder_unavailable"), 0xfffda4af);
        }
    }

    private void reloadCatalog() {
        ClientSkinPacks.reload();
        if (YsmSupport.available()) YsmClientModels.reloadLocalModels();
        showNotice(tr("skin_pack.loading"), 0xff93c5fd);
    }

    private void showNotice(String msg, int color) {
        notice = msg == null ? "" : msg;
        noticeColor = color;
        noticeUntilMs = System.currentTimeMillis() + 2500L;
    }

    private void refreshCatalog() {
        allEntries.clear();
        if (activeCategory == Category.SKINS) {
            for (var pack : ClientSkinPacks.listings()) {
                String src = tr(pack.source().label) + " · " + pack.count();
                allEntries.add(new Entry(pack.rowId(), pack.name(), src, 0xff34d399));
            }
            if (YsmSupport.available()) {
                for (var model : YsmClientModels.models()) {
                    var listing = model.listing();
                    allEntries.add(new Entry(listing.rowId(), listing.name(), tr("skin_pack.ysm"), 0xffc084fc));
                }
            }
        } else if (activeCategory == Category.DEFAULTS) {
            allEntries.add(new Entry("bustling:steve", "Steve", tr("model_picker.badge_default"), 0xff38bdf8));
            allEntries.add(new Entry("bustling:alex", "Alex", tr("model_picker.badge_default"), 0xff60a5fa));
        } else {
            for (EntityType<?> type : MobLibrary.all()) {
                String id = MobLibrary.idOf(type);
                if (id == null || id.isBlank()) continue;
                String name = MobLibrary.displayNameOf(id);
                allEntries.add(new Entry(id, name, id, 0xfff59e0b));
            }
        }
    }

    private void rebuildRows() {
        rows.clear();
        String q = searchQuery.toLowerCase(Locale.ROOT);
        List<Entry> filtered = new ArrayList<>();
        for (Entry e : allEntries) {
            if (!q.isEmpty() && !e.name.toLowerCase(Locale.ROOT).contains(q)
                    && !e.id.toLowerCase(Locale.ROOT).contains(q)
                    && !e.sourceTag.toLowerCase(Locale.ROOT).contains(q)) {
                continue;
            }
            filtered.add(e);
        }
        contentHeight = filtered.size() * (ROW_H + ROW_GAP) + 4;
        int maxScroll = Math.max(0, contentHeight - listH);
        scrollOffset = Math.clamp(scrollOffset, 0, maxScroll);

        int y = listY + 2 - scrollOffset;
        int btnH = 15;
        int repW = 36;
        int addW = 42;
        for (Entry e : filtered) {
            if (y + ROW_H >= listY && y <= listY + listH) {
                int addX = listX + listW - addW - 5;
                int repX = addX - repW - 3;
                int btnY = y + (ROW_H - btnH) / 2;
                rows.add(new RowRect(e, listX + 2, y, listW - 4, ROW_H,
                        repX, btnY, repW, btnH, addX, btnY, addW, btnH));
            }
            y += ROW_H + ROW_GAP;
        }
    }

    private void applyEntry(Entry entry, boolean replaceAll) {
        if (entry == null || owner == null || !ClientCrowdStore.planningReady()) return;
        if (JurisdictionZones.applyModelToSquad(owner, teamIndex, entry.id, "", entry.name, replaceAll)) {
            CrowdData.save();
            WorldSystem.invalidate();
            ToolSounds.commit();
            if (onChanged != null) onChanged.run();
            if (replaceAll && minecraft != null) {
                minecraft.setScreen(parent);
            } else {
                showNotice(tr(replaceAll ? "model_picker.replaced_ok" : "model_picker.added_ok", entry.name), 0xff6ee7b7);
            }
        } else {
            ToolSounds.step(false);
            showNotice(tr("jurisdiction.force_drop_full"), 0xfffda4af);
        }
    }

    @Override public void tick() {
        super.tick();
        if (skinRevision != ClientSkinPacks.revision() || ysmRevision != YsmClientModels.revision()) {
            skinRevision = ClientSkinPacks.revision();
            ysmRevision = YsmClientModels.revision();
            if (activeCategory == Category.SKINS) {
                refreshCatalog();
                rebuildRows();
            }
        }
    }

    @Override public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (searchBox != null && searchBox.isFocused()) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                searchBox.setFocused(false);
                setFocused(null);
                return true;
            }
            return searchBox.keyPressed(keyCode, scanCode, modifiers) || true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (x >= listX && x < listX + listW && y >= listY && y < listY + listH) {
            int maxScroll = Math.max(0, contentHeight - listH);
            if (maxScroll > 0) {
                scrollOffset = Math.clamp(scrollOffset - (int) Math.round(dy * 22), 0, maxScroll);
                rebuildRows();
            }
            return true;
        }
        return super.mouseScrolled(x, y, dx, dy);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && x >= listX && x < listX + listW && y >= listY && y < listY + listH) {
            for (var r : rows) {
                if (x >= r.repX && x < r.repX + r.repW && y >= r.repY && y < r.repY + r.repH) {
                    applyEntry(r.entry, true);
                    return true;
                }
                if (x >= r.addX && x < r.addX + r.addW && y >= r.addY && y < r.addY + r.addH) {
                    applyEntry(r.entry, false);
                    return true;
                }
            }
        }
        return false;
    }

    @Override protected void drawContent(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(listX, listY, listX + listW, listY + listH, 0xff111a24);
        g.renderOutline(listX, listY, listW, listH, 0xff26384b);

        g.enableScissor(listX + 1, listY + 1, listX + listW - 1, listY + listH - 1);
        try {
            if (rows.isEmpty()) {
                String empty = activeCategory == Category.SKINS
                        ? tr(ClientSkinPacks.loading() ? "skin_pack.loading" : "model_picker.empty_skins")
                        : tr("model_picker.empty_search");
                g.drawCenteredString(font, UiKit.ellipsis(font, empty, listW - 14), listX + listW / 2, listY + listH / 2 - 4, UiTheme.muted);
            } else {
                for (var r : rows) {
                    boolean hov = mouseX >= r.x && mouseX < r.x + r.w && mouseY >= r.y && mouseY < r.y + r.h;
                    g.fill(r.x, r.y, r.x + r.w, r.y + r.h, hov ? 0xff1e2f42 : 0xff172331);
                    g.fill(r.x, r.y, r.x + 2, r.y + r.h, r.entry.badgeColor);
                    int textMax = Math.max(36, r.repX - (r.x + 9));
                    g.drawString(font, UiKit.ellipsis(font, r.entry.name, textMax), r.x + 7, r.y + 4, 0xfff8fafc, false);
                    g.drawString(font, UiKit.ellipsis(font, r.entry.sourceTag, textMax), r.x + 7, r.y + 15, 0xff94a3b8, false);

                    boolean repHov = mouseX >= r.repX && mouseX < r.repX + r.repW && mouseY >= r.repY && mouseY < r.repY + r.repH;
                    g.fill(r.repX, r.repY, r.repX + r.repW, r.repY + r.repH, repHov ? 0xff28506e : 0xff1b384f);
                    String repTxt = tr("model_picker.replace_btn");
                    g.drawString(font, repTxt, r.repX + (r.repW - font.width(repTxt)) / 2, r.repY + 4, 0xffbae6fd, false);

                    boolean addHov = mouseX >= r.addX && mouseX < r.addX + r.addW && mouseY >= r.addY && mouseY < r.addY + r.addH;
                    g.fill(r.addX, r.addY, r.addX + r.addW, r.addY + r.addH, addHov ? 0xff1f5c45 : 0xff164232);
                    String addTxt = tr("model_picker.add_btn");
                    g.drawString(font, addTxt, r.addX + (r.addW - font.width(addTxt)) / 2, r.addY + 4, 0xffa7f3d0, false);
                }
            }
        } finally {
            g.disableScissor();
        }

        int maxScroll = Math.max(0, contentHeight - listH);
        if (maxScroll > 0) {
            int trackH = Math.max(10, listH - 4);
            int thumbH = Math.max(18, (int) ((long) trackH * listH / Math.max(1, contentHeight)));
            int thumbY = listY + 2 + (int) ((long) (trackH - thumbH) * scrollOffset / maxScroll);
            g.fill(listX + listW - 3, thumbY, listX + listW - 1, thumbY + thumbH, 0xaa000000 | activeCategory.color);
        }

        if (!notice.isEmpty() && System.currentTimeMillis() < noticeUntilMs) {
            int nw = font.width(notice);
            int nx = listX + (listW - nw) / 2;
            int ny = listY + listH - 16;
            g.fill(nx - 6, ny - 2, nx + nw + 6, ny + 11, 0xe8101a26);
            g.drawString(font, notice, nx, ny + 1, noticeColor, false);
        }
    }
}
