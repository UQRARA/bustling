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

final class CrowdBehaviorScreen extends UiScreen {
    private static final int COLUMNS = 9;
    private static final int SEAT_COLUMNS = 4;
    private static final int PAGE_SIZE = SEAT_COLUMNS * 3;
    private static final int GRID_Y = 47;
    private final Screen parent;
    private int stride, seatX, inventoryX, hotbarY, page;
    private List<String> configured;
    private UiButton previous, next;

    CrowdBehaviorScreen(Screen parent) {
        super(tr("world.behavior"));
        this.parent = parent;
    }

    @Override protected Screen parentScreen() { return parent; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected boolean showReset() { return false; }
    @Override protected int nominalWidth() { return 277; }
    @Override protected int nominalHeight() { return 191; }
    @Override protected int titleIcon() { return UiIcons.WORLD_BEHAVIOR; }
    @Override protected int accentColor() { return 0x86b6d6; }

    @Override protected void buildWidgets() {
        stride = Math.clamp(Math.min((panelW - 29) / 13, (panelH - GRID_Y - 66) / 4), 9, 18);
        seatX = 11;
        inventoryX = panelW - 11 - COLUMNS * stride;
        hotbarY = GRID_Y + 3 * stride + 5;
        configured = CrowdSeat.configuredBlocks();
        page = Math.min(page, lastPage());
        addRenderableWidget(new UiButton(px(11), py(panelH - 27), panelW - 22, 17, tr("umbrella.title"),
                UiIcons.NAV_RIGHT, UiButton.Style.ROW, () -> minecraft.setScreen(new UmbrellaScreen(this))));
        previous = addRenderableWidget(new UiButton(px(seatX), py(hotbarY), 17, 16, "",
                UiIcons.NAV_LEFT, UiButton.Style.BUTTON, () -> changePage(-1)));
        next = addRenderableWidget(new UiButton(px(seatX + SEAT_COLUMNS * stride - 17), py(hotbarY), 17, 16, "",
                UiIcons.NAV_RIGHT, UiButton.Style.BUTTON, () -> changePage(1)));
        addRenderableWidget(new UiValue(px(panelW - 81), py(panelH - 49), 69, 17, 0, 100, 5, CrowdSeat::chance,
                value -> {
                    CrowdSeat.setChance((int)value);
                    WorldSystem.save();
                }, 0, true));
    }

    private int lastPage() { return Math.max(0, (configured.size() - 1) / PAGE_SIZE); }
    private void changePage(int offset) { page = Math.clamp(page + offset, 0, lastPage()); }

    private int cellAt(double x, double y, int startX, int startY, int columns, int rows) {
        int dx = (int)Math.floor(x - px(startX)), dy = (int)Math.floor(y - py(startY));
        if (dx < 0 || dy < 0 || dx >= columns * stride || dy >= rows * stride
                || dx % stride == stride - 1 || dy % stride == stride - 1) return -1;
        return dy / stride * columns + dx / stride;
    }

    private int inventoryAt(double x, double y) {
        int slot = cellAt(x, y, inventoryX, GRID_Y, COLUMNS, 3);
        return slot >= 0 ? slot + COLUMNS : cellAt(x, y, inventoryX, hotbarY, COLUMNS, 1);
    }

    private ItemStack inventoryStack(int slot) {
        return minecraft.player == null || slot < 0 ? ItemStack.EMPTY : minecraft.player.getInventory().getItem(slot);
    }

    private ItemStack seatStack(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id)).asItem().getDefaultInstance();
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            int slot = inventoryAt(x, y);
            if (slot < 0) return false;
            if (inventoryStack(slot).getItem() instanceof BlockItem item) {
                if (CrowdSeat.add(item.getBlock())) {
                    configured = CrowdSeat.configuredBlocks();
                    page = lastPage();
                    WorldSystem.save();
                }
            }
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            int slot = cellAt(x, y, seatX, GRID_Y, SEAT_COLUMNS, 3);
            int index = page * PAGE_SIZE + slot;
            if (slot < 0 || index >= configured.size()) return false;
            String id = configured.get(index);
            if (hasShiftDown()) {
                CrowdSeat.remove(id);
                configured = CrowdSeat.configuredBlocks();
                page = Math.min(page, lastPage());
            } else CrowdSeat.toggleHeight(id);
            WorldSystem.save();
            return true;
        }
        return false;
    }

    @Override protected void drawContent(GuiGraphics gg, int x, int y, float tick) {
        UiKit.text(gg, tr("seat.blocks"), px(seatX), py(GRID_Y - 12), UiTheme.text);
        UiKit.text(gg, tr("seat.inventory"), px(inventoryX), py(GRID_Y - 12), UiTheme.text);
        int selected = cellAt(x, y, seatX, GRID_Y, SEAT_COLUMNS, 3);
        for (int i = 0; i < PAGE_SIZE; i++) {
            int index = page * PAGE_SIZE + i;
            String id = index < configured.size() ? configured.get(index) : null;
            drawSlot(gg, seatX + i % SEAT_COLUMNS * stride, GRID_Y + i / SEAT_COLUMNS * stride,
                    id == null ? ItemStack.EMPTY : seatStack(id), i == selected && id != null, true, id != null);
        }
        int hovered = inventoryAt(x, y);
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            ItemStack stack = inventoryStack(i);
            int rowY = i < COLUMNS ? hotbarY : GRID_Y + (i / COLUMNS - 1) * stride;
            boolean block = stack.getItem() instanceof BlockItem;
            drawSlot(gg, inventoryX + i % COLUMNS * stride, rowY, stack, block && hovered == i, block, false);
        }
        previous.active = page > 0;
        next.active = page < lastPage();
        UiKit.textCenter(gg, (page + 1) + "/" + (lastPage() + 1), px(seatX + SEAT_COLUMNS * stride / 2),
                py(hotbarY + 4), UiTheme.muted);
        UiKit.text(gg, UiKit.ellipsis(font, tr("seat.pick_tip"), panelW - 22), px(11), py(panelH - 63), UiTheme.muted);
        UiKit.text(gg, tr("seat.chance"), px(11), py(panelH - 44), UiTheme.text);
    }

    private void drawSlot(GuiGraphics gg, int x, int y, ItemStack stack, boolean hovered, boolean enabled, boolean configured) {
        x = px(x);
        y = py(y);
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
        int slot = cellAt(x, y, seatX, GRID_Y, SEAT_COLUMNS, 3);
        int index = page * PAGE_SIZE + slot;
        if (slot >= 0 && index < configured.size()) {
            String id = configured.get(index);
            var stack = seatStack(id);
            if (stack.isEmpty()) gg.renderTooltip(font, Component.literal(id), x, y);
            else gg.renderComponentTooltip(font, List.of(stack.getHoverName(),
                    Component.literal(tr(CrowdSeat.height(id) == CrowdSeat.Height.HALF ? "seat.half_height" : "seat.full_height"))
                            .withStyle(net.minecraft.ChatFormatting.GRAY),
                    Component.literal(tr("seat.remove_tip")).withStyle(net.minecraft.ChatFormatting.DARK_GRAY)), x, y);
            return;
        }
        var stack = inventoryStack(inventoryAt(x, y));
        if (!stack.isEmpty() && stack.getItem() instanceof BlockItem) gg.renderTooltip(font, stack, x, y);
    }
}
