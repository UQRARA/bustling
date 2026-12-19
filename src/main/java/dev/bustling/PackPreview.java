package dev.bustling;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/** One transient model tooltip per picker, clamped inside the screen safe viewport. */
final class PackPreview {
    private static final String PROXY = "ysm-pack-picker";
    private static final int GAP = 10;
    private static final int HOVER_DELAY = 140;
    private ClientSkinPacks.Listing hovered;
    private long entered;
    private boolean failed;

    boolean draw(GuiGraphics g, int mouseX, int mouseY, ClientSkinPacks.Listing row) {
        long now = Util.getMillis();
        if (!java.util.Objects.equals(hovered, row)) {
            clear();
            hovered = row;
            entered = now;
        }
        if (row == null || now - entered < HOVER_DELAY) return false;
        UiRect safe = UiRect.of(UiMetrics.OVERLAY_MARGIN, UiMetrics.OVERLAY_MARGIN,
                Math.max(0, g.guiWidth() - 2 * UiMetrics.OVERLAY_MARGIN),
                Math.max(0, g.guiHeight() - 2 * UiMetrics.OVERLAY_MARGIN));
        int w = Math.min(104, safe.w());
        int h = Math.min(111, safe.h());
        if (w < 48 || h < 54) return false;
        UiRect box = UiRect.placeNearCursor(mouseX, mouseY, w, h, GAP, safe);
        g.flush();
        var pose = g.pose();
        pose.pushPose();
        try {
            pose.translate(0, 0, 400);
            drawTooltip(g, row, box, now);
        } finally {
            pose.popPose();
        }
        return true;
    }

    private void drawTooltip(GuiGraphics g, ClientSkinPacks.Listing row, UiRect box, long now) {
        int left = box.x(), top = box.y(), w = box.w(), h = box.h();
        int center = box.centerX();
        var font = Minecraft.getInstance().font;
        g.fill(left, top, left + w, top + h, UiStyle.orbit() ? 0xff000000 | UiTheme.panel : 0xFF19232E);
        g.renderOutline(left, top, w, h, 0xFF60798A);
        g.fill(left + 1, top + 1, left + w - 1, top + 16, UiStyle.orbit() ? UiStyle.SELECTED : 0xFF2A3B49);
        UiKit.fillA(g, left + 1, top + 16, w - 2, 1, UiTheme.copper, 130);
        UiKit.textCenter(g, UiKit.ellipsis(font, row.name(), w - 8), center, top + 5, UiTheme.text);
        boolean details = !row.description().isBlank() && h >= 72;
        int bottom = top + h - (details ? 15 : 2);
        float scale = Math.min(29, (bottom - top - 17) * .34f);
        float spin = 24 + (now - entered - HOVER_DELAY) % 6800 * (360f / 6800);
        g.flush();
        boolean rendered = false;
        try (var clip = UiScissor.push(g, left + 1, top + 17, Math.max(0, w - 2), Math.max(0, bottom - (top + 17)))) {
            if (!failed) rendered = drawModel(g, row, center, bottom - 10, scale, spin, now);
        } catch (RuntimeException | LinkageError failure) {
            failed = true;
            Bustling.LOGGER.warn("Could not preview skin pack {}", row.rowId(), failure);
        }
        if (!rendered) UiKit.textCenter(g, Texts.tr("edit.no_preview"), center, (top + 17 + bottom) / 2, UiTheme.dim);
        if (details) UiKit.textCenter(g, UiKit.ellipsis(font, row.description(), w - 8), center, top + h - 12, UiTheme.muted);
    }

    private static boolean drawModel(GuiGraphics g, ClientSkinPacks.Listing row, int x, int floor,
                                     float scale, float spin, long time) {
        if (row.source() == ClientSkinPacks.Source.YSM) {
            var entity = YsmClientModels.instance(PROXY, 0, row.rowId(), "");
            if (entity == null) return false;
            ModelPreview.entity(g, entity, x, floor, scale, spin, time);
        } else {
            var skin = ClientSkinPacks.previewSkin(row.rowId());
            if (skin == null) return false;
            ModelPreview.skin(g, skin, x, floor, scale, spin);
        }
        return true;
    }

    void clear() {
        if (hovered != null && hovered.source() == ClientSkinPacks.Source.YSM) YsmClientModels.releasePreview(PROXY);
        hovered = null;
        failed = false;
    }
}
