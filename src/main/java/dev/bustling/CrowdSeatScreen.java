package dev.bustling;

import static dev.bustling.Texts.tr;

import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

final class CrowdSeatScreen extends UiScreen {
    private static final int COLUMNS = 9;
    private static final int SEAT_COLUMNS = 4;
    private static final int PAGE_SIZE = SEAT_COLUMNS * 3;
    private static final int VALUE_W = 64;
    private static final int SUFFIX_W = 10;

    private final Screen parent;
    private UiRect seatCard = UiRect.EMPTY;
    private UiRect invCard = UiRect.EMPTY;
    private UiRect tipRect = UiRect.EMPTY;
    private UiRect footerCard = UiRect.EMPTY;
    private int stride, seatGridX, invGridX, gridTopY, hotbarY, page;
    private List<String> configured = List.of();
    private UiButton previous, next;

    CrowdSeatScreen(Screen parent) {
        super(tr("seat.title"));
        this.parent = parent;
    }

    @Override protected Screen parentScreen() { return parent; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected boolean showReset() { return false; }
    @Override protected int nominalWidth() { return 292; }
    @Override protected int nominalHeight() { return 182; }
    @Override protected int titleIcon() { return UiIcons.WORLD_BEHAVIOR; }
    @Override protected int accentColor() { return 0x86b6d6; }

    @Override protected void buildWidgets() {
        UiRect area = bodyRect;
        footerCard = area.bottomSlice(22);
        area = area.trimBottom(22, 3);
        tipRect = area.bottomSlice(10);
        area = area.trimBottom(10, 4);

        // Compute optimal slot stride so both 4-col seats and 9-col inventory fit cleanly inside their cards
        int cardPadX = 6, cardPadTop = 15, cardPadBottom = 6;
        int maxStrideW = (area.w() - UiMetrics.GAP - 4 * cardPadX) / (SEAT_COLUMNS + COLUMNS);
        int maxStrideH = (area.h() - cardPadTop - cardPadBottom - 5) / 4;
        stride = ForgeJdk.clamp(Math.min(maxStrideW, maxStrideH), 9, 18);

        int seatCardW = SEAT_COLUMNS * stride + 2 * cardPadX;
        int invCardW = COLUMNS * stride + 2 * cardPadX;
        int totalCardsW = seatCardW + UiMetrics.GAP + invCardW;
        UiRect cardsBand = area.center(Math.min(area.w(), totalCardsW), area.h());
        seatCard = cardsBand.leftSlice(Math.min(cardsBand.w(), seatCardW));
        invCard = cardsBand.rightSlice(Math.min(cardsBand.w(), invCardW));

        seatGridX = seatCard.x() + (seatCard.w() - SEAT_COLUMNS * stride) / 2;
        invGridX = invCard.x() + (invCard.w() - COLUMNS * stride) / 2;
        gridTopY = seatCard.y() + cardPadTop;
        hotbarY = gridTopY + 3 * stride + 5;

        configured = seatIds();
        page = Math.min(page, lastPage());
        int navH = Math.min(16, Math.max(12, stride - 1));
        previous = addRenderableWidget(new UiButton(seatGridX, hotbarY, 16, navH, "",
                UiIcons.NAV_LEFT, UiButton.Style.BUTTON, () -> changePage(-1)).accent(accent));
        next = addRenderableWidget(new UiButton(seatGridX + SEAT_COLUMNS * stride - 16, hotbarY, 16, navH, "",
                UiIcons.NAV_RIGHT, UiButton.Style.BUTTON, () -> changePage(1)).accent(accent));

        UiRect footerInner = footerCard.inset(UiMetrics.GAP, 3);
        int valH = Math.min(16, Math.max(12, footerInner.h()));
        int valY = footerInner.y() + (footerInner.h() - valH) / 2;
        addRenderableWidget(new UiValue(footerInner.right() - SUFFIX_W - VALUE_W, valY, VALUE_W, valH, 0, 100, 5,
                () -> ClientBehavior.remote == null ? CrowdSeat.chance() : ClientBehavior.remote.chance,
                value -> {
                    if (ClientBehavior.locked()) return;
                    if (ClientBehavior.remote == null) CrowdSeat.setChance((int) value);
                    else ClientBehavior.remote.chance = (int)value;
                    ClientBehavior.save();
                }, 0, true));
    }

    private List<String> seatIds() {
        return ClientBehavior.remote == null ? CrowdSeat.configuredBlocks() : List.copyOf(ClientBehavior.remote.seats.keySet());
    }

    private boolean addSeat(BlockItem item) {
        var block = item.getBlock();
        if (ClientBehavior.remote == null) return CrowdSeat.add(block);
        var seats = ClientBehavior.remote.seats;
        String id = BuiltInRegistries.BLOCK.getKey(block).toString();
        return seats.size() < 64 && id.length() <= 160 && seats.putIfAbsent(id, CrowdSeat.defaultHeight(block)) == null;
    }

    private int lastPage() { return Math.max(0, (configured.size() - 1) / PAGE_SIZE); }
    private void changePage(int offset) { page = ForgeJdk.clamp(page + offset, 0, lastPage()); }

    private int cellAt(double x, double y, int startX, int startY, int columns, int rows) {
        int dx = (int) Math.floor(x - startX), dy = (int) Math.floor(y - startY);
        if (dx < 0 || dy < 0 || dx >= columns * stride || dy >= rows * stride
                || dx % stride == stride - 1 || dy % stride == stride - 1) return -1;
        return dy / stride * columns + dx / stride;
    }

    private int inventoryAt(double x, double y) {
        int slot = cellAt(x, y, invGridX, gridTopY, COLUMNS, 3);
        return slot >= 0 ? slot + COLUMNS : cellAt(x, y, invGridX, hotbarY, COLUMNS, 1);
    }

    private ItemStack inventoryStack(int slot) {
        return minecraft.player == null || slot < 0 ? ItemStack.EMPTY : minecraft.player.getInventory().getItem(slot);
    }

    private ItemStack seatStack(String id) {
        return BuiltInRegistries.BLOCK.get(new ResourceLocation(id)).asItem().getDefaultInstance();
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;
        if (ClientBehavior.locked()) return false;
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            int slot = inventoryAt(x, y);
            if (slot < 0) return false;
            if (inventoryStack(slot).getItem() instanceof BlockItem item) {
                if (addSeat(item)) {
                    configured = seatIds();
                    page = lastPage();
                    ClientBehavior.save();
                }
            }
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            int slot = cellAt(x, y, seatGridX, gridTopY, SEAT_COLUMNS, 3);
            int index = page * PAGE_SIZE + slot;
            if (slot < 0 || index >= configured.size()) return false;
            String id = configured.get(index);
            if (hasShiftDown()) {
                if (ClientBehavior.remote == null) CrowdSeat.remove(id);
                else ClientBehavior.remote.seats.remove(id);
                configured = seatIds();
                page = Math.min(page, lastPage());
            } else if (ClientBehavior.remote == null) CrowdSeat.toggleHeight(id);
            else ClientBehavior.remote.seats.computeIfPresent(id, (k,h) ->
                    h == CrowdSeat.Height.HALF ? CrowdSeat.Height.FULL : CrowdSeat.Height.HALF);
            ClientBehavior.save();
            return true;
        }
        return false;
    }

    @Override protected void drawContent(GuiGraphics gg, int x, int y, float tick) {
        if (ClientBehavior.remote != null) {
            configured = seatIds();
            page = Math.min(page, lastPage());
        }
        UiKit.sectionCard(gg, seatCard, accent);
        UiKit.sectionCard(gg, invCard, -1);
        UiKit.sectionCard(gg, footerCard, -1);

        UiKit.text(gg, UiKit.ellipsis(font, tr("seat.blocks"), seatCard.w() - 12), seatGridX, seatCard.y() + 4, UiTheme.text);
        UiKit.text(gg, UiKit.ellipsis(font, tr("seat.inventory"), invCard.w() - 12), invGridX, invCard.y() + 4, UiTheme.text);

        int selected = cellAt(x, y, seatGridX, gridTopY, SEAT_COLUMNS, 3);
        for (int i = 0; i < PAGE_SIZE; i++) {
            int index = page * PAGE_SIZE + i;
            String id = index < configured.size() ? configured.get(index) : null;
            drawSlot(gg, seatGridX + i % SEAT_COLUMNS * stride, gridTopY + i / SEAT_COLUMNS * stride,
                    id == null ? ItemStack.EMPTY : seatStack(id), i == selected && id != null, true, id != null);
        }
        int hovered = inventoryAt(x, y);
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            ItemStack stack = inventoryStack(i);
            int rowY = i < COLUMNS ? hotbarY : gridTopY + (i / COLUMNS - 1) * stride;
            boolean block = stack.getItem() instanceof BlockItem;
            drawSlot(gg, invGridX + i % COLUMNS * stride, rowY, stack, block && hovered == i, block, false);
        }

        previous.active = page > 0;
        next.active = page < lastPage();
        UiKit.textCenter(gg, (page + 1) + "/" + (lastPage() + 1), seatGridX + SEAT_COLUMNS * stride / 2,
                hotbarY + Math.max(0, (previous.getHeight() - UiKit.FONT_H) / 2), UiTheme.muted);
        UiKit.text(gg, UiKit.ellipsis(font, tr("seat.pick_tip"), tipRect.w()), tipRect.x(), tipRect.y() + 1, UiTheme.muted);

        UiRect footerInner = footerCard.inset(UiMetrics.GAP, 3);
        UiKit.labeledRow(gg, font, footerInner, VALUE_W + SUFFIX_W + 2, UiMetrics.GAP_TIGHT, -1,
                tr("seat.chance"), accent, UiTheme.text);
        UiKit.textRight(gg, "%", footerInner.right(), footerInner.y() + (footerInner.h() - UiKit.FONT_H) / 2, UiTheme.muted);
    }

    private void drawSlot(GuiGraphics gg, int x, int y, ItemStack stack, boolean hovered, boolean enabled, boolean configured) {
        int size = stride - 1;
        UiKit.field(gg, x, y, size, size, UiTheme.field);
        if (!stack.isEmpty()) {
            int icon = Math.min(16, size - 2);
            gg.pose().pushPose();
            gg.pose().translate(x + (size - icon) / 2f, y + (size - icon) / 2f, 0);
            gg.pose().scale(icon / 16f, icon / 16f, 1);
            gg.renderItem(stack, 0, 0);
            gg.pose().popPose();
            if (!enabled) gg.fill(x + 1, y + 1, x + size - 1, y + size - 1, 200, UiTheme.alpha(UiTheme.shade, 155));
        } else if (configured) {
            UiKit.textCenter(gg, "?", x + size / 2, y + (size - 8) / 2, UiTheme.muted);
        }
        if (hovered) gg.renderOutline(x, y, size, size, UiTheme.alpha(accent, 235));
    }

    @Override protected void drawOverlay(GuiGraphics gg, int x, int y) {
        int slot = cellAt(x, y, seatGridX, gridTopY, SEAT_COLUMNS, 3);
        int index = page * PAGE_SIZE + slot;
        if (slot >= 0 && index < configured.size()) {
            String id = configured.get(index);
            var stack = seatStack(id);
            if (stack.isEmpty()) gg.renderTooltip(font, Component.literal(id), x, y);
            else gg.renderComponentTooltip(font, List.of(stack.getHoverName(),
                    Component.literal(tr((ClientBehavior.remote == null ? CrowdSeat.height(id) : ClientBehavior.remote.seats.get(id)) == CrowdSeat.Height.HALF ? "seat.half_height" : "seat.full_height"))
                            .withStyle(net.minecraft.ChatFormatting.GRAY),
                    Component.literal(tr("seat.remove_tip")).withStyle(net.minecraft.ChatFormatting.DARK_GRAY)), x, y);
            return;
        }
        var stack = inventoryStack(inventoryAt(x, y));
        if (!stack.isEmpty() && stack.getItem() instanceof BlockItem) gg.renderTooltip(font, stack, x, y);
    }
}
