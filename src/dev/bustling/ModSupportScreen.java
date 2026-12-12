package dev.bustling;

import static dev.bustling.Texts.tr;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.fml.ModList;

/** Modal window listing compatible mods (excluding Iris/JEI), highlighting active ones and allowing click toggles. */
final class ModSupportScreen extends UiScreen {
    private static final int COLS = 2;
    private static final int CARD_H = 33, ROW_GAP = 5;

    record ModEntry(String modId, String key, int icon, int color) {}

    static final List<ModEntry> COMPAT_MODS = List.of(
            new ModEntry("yes_steve_model", "ysm", UiIcons.APPEARANCE_SKIN, 0x4ee6b8),
            new ModEntry("realisticcruelty", "realisticcruelty", UiIcons.MODE_DELETE, 0xe05d5d),
            new ModEntry("customnpcs", "customnpcs", UiIcons.STAT_PEOPLE, 0x68b7ff),
            new ModEntry("tacz", "tacz", UiIcons.EQUIPMENT, 0xf2a65a),
            new ModEntry("sable", "sable", UiIcons.MODE_AREA, 0x7cc8e8),
            new ModEntry("create", "create", UiIcons.WORLD_CPU, 0xe6c15c),
            new ModEntry("voxy", "voxy", UiIcons.WORLD_ACTIVE, 0x8dd67c),
            new ModEntry("xaeroworldmap", "xaeroworldmap", UiIcons.LAYERS, 0x6fd4a2)
    );

    private final Screen parent;
    private final UiScrollArea scrollArea = new UiScrollArea(19);
    private UiRect summaryRect = UiRect.EMPTY;
    private UiRect gridViewport = UiRect.EMPTY;
    private ModEntry hovered;

    ModSupportScreen(Screen parent) {
        super(tr("world.support_title"));
        this.parent = parent;
    }

    static int loadedCount() {
        int n = 0;
        ModList list = ModList.get();
        for (ModEntry entry : COMPAT_MODS) {
            if (list.isLoaded(entry.modId()) && !WorldSystem.isCompatDisabled(entry.modId())) n++;
        }
        return n;
    }

    @Override protected int accentColor() { return 0x86B6D6; }
    @Override protected int titleIcon() { return UiIcons.ACT_FOLDER; }
    @Override protected String titleText() { return tr("world.support_title"); }
    @Override protected Screen parentScreen() { return parent; }
    @Override protected boolean showReset() { return false; }
    @Override protected boolean hasSettingsShortcut() { return false; }

    @Override protected void buildWidgets() {
        UiRect area = bodyRect;
        summaryRect = area.topSlice(13);
        gridViewport = area.trimTop(13, 4);
        int rows = (COMPAT_MODS.size() + COLS - 1) / COLS;
        int contentH = rows * CARD_H + Math.max(0, rows - 1) * ROW_GAP;
        scrollArea.configure(gridViewport, contentH);
    }

    private UiRect cardRect(int index) {
        UiRect content = scrollArea.contentRect();
        UiRect[] cols = content.columns(COLS, UiMetrics.GAP);
        int col = index % COLS;
        int row = index / COLS;
        int y = content.y() + row * (CARD_H + ROW_GAP) - scrollArea.scroll();
        return UiRect.of(cols[col].x(), y, cols[col].w(), CARD_H);
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollArea.mouseScrolled(mouseX, mouseY, scrollY)) return true;
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && gridViewport.contains(mouseX, mouseY)) {
            ModList modList = ModList.get();
            for (int i = 0; i < COMPAT_MODS.size(); i++) {
                ModEntry entry = COMPAT_MODS.get(i);
                if (cardRect(i).contains(mouseX, mouseY)) {
                    if (!modList.isLoaded(entry.modId())) return true;
                    boolean next = WorldSystem.toggleCompat(entry.modId());
                    ToolSounds.step(next);
                    if ("sable".equals(entry.modId()) && !next) SableObstacles.clear();
                    if ("create".equals(entry.modId()) && !next) CreateObstacles.clear();
                    if ("yes_steve_model".equals(entry.modId()) && !next) YsmClientModels.clearProxies();
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override protected void drawContent(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        hovered = null;
        Font font = Minecraft.getInstance().font;
        int activeCount = loadedCount();
        String hoverHint = tr("world.support_hover_hint");
        int hintW = font.width(hoverHint);
        String summary = tr("world.support_summary", activeCount, COMPAT_MODS.size());
        UiKit.text(gg, UiKit.ellipsis(font, summary, Math.max(0, summaryRect.w() - hintW - 8)),
                summaryRect.x(), summaryRect.y() + 2, UiTheme.muted);
        if (summaryRect.w() >= hintW + 40) {
            UiKit.textRight(gg, hoverHint, summaryRect.right(), summaryRect.y() + 2, UiTheme.dim);
        }

        ModList modList = ModList.get();
        boolean inViewport = gridViewport.contains(mouseX, mouseY);

        try (var clip = UiScissor.push(gg, scrollArea.contentRect())) {
            for (int i = 0; i < COMPAT_MODS.size(); i++) {
                ModEntry entry = COMPAT_MODS.get(i);
                UiRect card = cardRect(i);
                if (card.bottom() <= gridViewport.y() || card.y() >= gridViewport.bottom()) continue;

                int cx = card.x(), cy = card.y(), cardW = card.w();
                boolean installed = modList.isLoaded(entry.modId());
                boolean enabled = installed && !WorldSystem.isCompatDisabled(entry.modId());
                boolean over = inViewport && card.contains(mouseX, mouseY);
                if (over) hovered = entry;

                int cardFill = enabled ? entry.color() : (installed ? 0x6f7f91 : UiTheme.card);
                int fillAlpha = enabled ? (over ? 58 : 36) : (installed ? (over ? 55 : 28) : (over ? 50 : 28));
                UiKit.fillA(gg, cx, cy, cardW, CARD_H, UiTheme.card, 185);
                UiKit.fillA(gg, cx, cy, cardW, CARD_H, cardFill, fillAlpha);
                int borderColor = enabled ? (0xff000000 | entry.color())
                        : (installed ? (over ? 0xff9fb0c2 : 0xff5a6a7c) : (over ? 0xff556476 : 0xff2f3c4b));
                gg.renderOutline(cx, cy, cardW, CARD_H, borderColor);
                if (enabled) {
                    UiKit.fillA(gg, cx + 1, cy + 1, 2, CARD_H - 2, entry.color(), 230);
                } else if (installed) {
                    UiKit.fillA(gg, cx + 1, cy + 1, 2, CARD_H - 2, 0xe8a962, 160);
                }

                int iconColor = enabled ? entry.color() : (installed ? 0x9aa8b6 : UiTheme.dim);
                UiKit.icon(gg, entry.icon(), cx + 7, cy + (CARD_H - 12) / 2, iconColor);

                String name = tr("world.support." + entry.key() + ".name");
                String badge = tr(enabled ? "world.support_active" : (installed ? "world.support_disabled" : "world.support_missing"));
                int badgeColor = enabled ? entry.color() : (installed ? 0xe8a962 : UiTheme.dim);
                int badgeW = font.width(badge);
                int nameMaxW = Math.max(16, cardW - 30 - badgeW - 6);
                UiKit.text(gg, UiKit.ellipsis(font, name, nameMaxW), cx + 23, cy + 7, installed ? UiTheme.text : UiTheme.dim);
                UiKit.textRight(gg, badge, cx + cardW - 6, cy + 7, badgeColor);

                String shortDesc = UiKit.ellipsis(font, tr("world.support." + entry.key() + ".desc"), Math.max(0, cardW - 30));
                UiKit.text(gg, shortDesc, cx + 23, cy + 19, enabled ? UiTheme.muted : UiTheme.dim);
            }
        }
        scrollArea.drawChrome(gg, accent);
    }

    @Override protected void drawOverlay(GuiGraphics gg, int mouseX, int mouseY) {
        if (hovered == null) return;
        boolean installed = ModList.get().isLoaded(hovered.modId());
        boolean enabled = installed && !WorldSystem.isCompatDisabled(hovered.modId());
        String stateKey = enabled ? "world.support_active" : (installed ? "world.support_disabled" : "world.support_missing");
        int headerColor = enabled ? (0xff000000 | hovered.color()) : (installed ? 0xffe8a962 : UiTheme.dim);
        String header = tr("world.support." + hovered.key() + ".name") + " · " + tr(stateKey);
        String desc = tr("world.support." + hovered.key() + ".desc");
        Font font = Minecraft.getInstance().font;
        List<FormattedCharSequence> lines = new ArrayList<>();
        lines.add(Component.literal(header).withColor(headerColor).getVisualOrderText());
        lines.addAll(font.split(Component.literal(desc).withColor(UiTheme.text), 196));
        if (installed) {
            lines.add(Component.literal(tr(enabled ? "world.support_click_disable" : "world.support_click_enable"))
                    .withColor(UiTheme.muted).getVisualOrderText());
        }
        gg.flush();
        gg.renderTooltip(font, lines, mouseX, mouseY);
    }
}
