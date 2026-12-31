package dev.bustling;

import static dev.bustling.Texts.tr;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

final class CrowdEquipmentScreen extends UiScreen {
    private enum View { OVERVIEW, RATIOS, INVENTORY }
    private static final int INVENTORY_COLUMNS = 9;
    private static final int HOTBAR = INVENTORY_COLUMNS;
    private static final EquipmentSlot[] WORN = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.OFFHAND
    };
    private static final CrowdLoadouts.Slot[] SLOTS = CrowdLoadouts.Slot.values();
    private static final int COUNT = CrowdLoadouts.CANDIDATES;
    private static final int[] COLORS = {0x88bbc0, 0xc8a16b, 0x9a90bc, 0xb88685, 0xa4b88b};

    private final Screen parent;
    private final CrowdEdits.Key key;
    private final CrowdTeams.Team target;
    private View view = View.OVERVIEW;
    private View returnView = View.OVERVIEW;
    private CrowdLoadouts.Slot selected = CrowdLoadouts.Slot.MAINHAND;
    private int candidate;
    private long revision = Long.MIN_VALUE;
    private CrowdData.Emitter layout;
    private CrowdTeams.Team group;
    private final List<UiValue> values = new ArrayList<>();
    private UiButton restore, clear;
    private int gridX, gridY, cell, slotStride, rowStride, sideX, sideW, sideY, valueStride, inventoryStride;

    CrowdEquipmentScreen(Screen parent, CrowdData.Emitter layout, CrowdTeams.Team team, String scope) {
        super(tr("equipment.title", scope));
        this.parent = parent;
        this.key = CrowdEdits.key(layout);
        this.target = team;
    }

    @Override protected Screen parentScreen() { return parent; }
    @Override protected int nominalWidth() { return 384; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected boolean showReset() { return false; }
    @Override protected int accentColor() { return target == null ? 0x8ab9ac : 0xcbb179; }
    @Override protected int titleIcon() { return UiIcons.EQUIPMENT; }
    @Override protected String backgroundMode() { return "edit"; }

    @Override protected void buildWidgets() {
        gridY = 41;
        rowStride = Compat1201.clamp((panelH - gridY - 23) / SLOTS.length, 14, 25);
        gridX = Compat1201.clamp(panelW / 6, 42, 55) + 12;
        int inventorySpace = Compat1201.clamp(panelW - 160, 105, 177);
        cell = Compat1201.clamp(Math.min(rowStride - 5, (panelW - gridX - inventorySpace) / COUNT - 2), 9, 20);
        slotStride = cell + 3;
        sideX = gridX + COUNT * slotStride + UiMetrics.GAP;
        sideW = panelW - sideX - UiMetrics.PAD;
        sideY = UiMetrics.HEADER_H + UiMetrics.PAD;
        valueStride = Compat1201.clamp((panelH - 82) / COUNT, 14, 21);
        int inventoryWidth = (sideW - UiMetrics.PAD_COMPACT * 2) / INVENTORY_COLUMNS;
        int inventoryHeight = (panelH - inventoryY() - 53) / 5;
        inventoryStride = Compat1201.clamp(Math.min(inventoryWidth, inventoryHeight), 8, 18);
        values.clear();
        restore = clear = null;
        if (view == View.OVERVIEW) return;
        addRenderableWidget(new UiButton(px(sideX + sideW - UiMetrics.PAD_COMPACT - 13), py(sideY + UiMetrics.GAP_TIGHT), 13, 12, "", UiIcons.NAV_LEFT,
                UiButton.Style.BUTTON, this::backView).tip(tr("common.back")));
        int sideBtnY = py(panelH - UiMetrics.PAD - UiMetrics.PAD_COMPACT - UiMetrics.ROW_H_COMPACT);
        if (view == View.RATIOS) {
            for (int i = 0; i < COUNT; i++) {
                int index = i;
                values.add(addRenderableWidget(new UiValue(px(sideX + sideW - 53), py(ratioY(i)), 40, 14, 0, 100, 1,
                        () -> percent(index), number -> setPercent(index, (int)number), 0, true)));
            }
            restore = addRenderableWidget(new UiButton(px(sideX + UiMetrics.PAD_COMPACT), sideBtnY, sideW - UiMetrics.PAD_COMPACT * 2, UiMetrics.ROW_H_COMPACT,
                    tr(target == null ? "equipment.reset_row" : "equipment.inherit"), -1, UiButton.Style.BUTTON, () -> update(List.of())));
        } else {
            clear = addRenderableWidget(new UiButton(px(sideX + UiMetrics.PAD_COMPACT), sideBtnY, sideW - UiMetrics.PAD_COMPACT * 2, UiMetrics.ROW_H_COMPACT,
                    tr("equipment.remove"), -1, UiButton.Style.BUTTON, () -> choose(CrowdLoadouts.EMPTY)));
        }
    }

    private void refresh() {
        long current = WorldSystem.allocationRevision();
        if (revision == current) return;
        revision = current;
        layout = null;
        group = null;
        for (var row : CrowdData.EMITTERS) {
            if (row == null || !key.equals(CrowdEdits.key(row))) continue;
            layout = row;
            if (target != null) {
                for (var team : CrowdTeams.of(row)) {
                    if (EditScreen.sameGroup(target, team)) { group = team; break; }
                }
            }
            break;
        }
    }

    private boolean ready() {
        refresh();
        return layout != null && (target == null || group != null) && ClientCrowdStore.planningReady();
    }

    private List<CrowdLoadouts.Choice> own(CrowdLoadouts.Slot slot) {
        refresh();
        return CrowdLoadouts.row(target == null ? layout == null ? null : layout.equipment
                : group == null ? null : group.equipment(), slot);
    }

    private List<CrowdLoadouts.Choice> shown(CrowdLoadouts.Slot slot) {
        var row = own(slot);
        return target != null && row.isEmpty() && layout != null && group != null
                ? CrowdLoadouts.row(layout.equipment, slot) : row;
    }

    private CrowdLoadouts.Choice choice(int index) { return CrowdLoadouts.cell(shown(selected), index); }
    private int percent(int index) { return choice(index).percent(); }

    private void update(List<CrowdLoadouts.Choice> changed) {
        if (!ready() || own(selected).equals(changed)) return;
        if (group == null) {
            layout.equipment = CrowdLoadouts.withRow(layout.equipment, selected, changed);
        } else {
            var teams = new ArrayList<>(CrowdTeams.of(layout));
            int index = teams.indexOf(group);
            if (index < 0) return;
            teams.set(index, group.withEquipment(CrowdLoadouts.withRow(group.equipment(), selected, changed)));
            layout.teams = List.copyOf(teams);
        }
        CrowdData.save();
        CrowdPresence.markInteractiveEdit();
        if (JurisdictionZones.isJurisdiction(layout) || parent instanceof JurisdictionScreen) WorldSystem.invalidate();
        refresh();
    }

    private void setPercent(int index, int number) {
        var before = shown(selected);
        var after = CrowdLoadouts.setPercent(before, index, number);
        if (!before.equals(after)) update(after);
    }

    private void choose(String id) { choose(id, null); }

    private void choose(String id, CrowdLoadouts.Gun gun) {
        var before = shown(selected);
        var after = CrowdLoadouts.setItem(before, candidate, id, gun);
        if (!before.equals(after)) update(after);
        changeView(returnView);
    }

    private int ratioY(int index) { return sideY + 25 + index * valueStride; }
    private int inventoryX() { return sideX + (sideW - INVENTORY_COLUMNS * inventoryStride) / 2; }
    private int inventoryY() { return sideY + 24; }
    private int hotbarY() { return inventoryY() + 3 * inventoryStride + 4; }
    private int wornY() { return hotbarY() + inventoryStride + 15; }

    private void changeView(View changed) {
        setFocused(null);
        view = changed;
        clearWidgets();
        init();
    }

    private void backView() { changeView(view == View.INVENTORY ? returnView : View.OVERVIEW); }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;
        for (var slot : SLOTS) {
            int line = py(gridY + slot.ordinal() * rowStride);
            if (y < line - 1 || y >= line + rowStride - 1 || x < px(8) || x >= px(sideX - 4)) continue;
            if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                setFocused(null);
                selected = slot;
                changeView(View.RATIOS);
                return true;
            }
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                int col = cellAt(x);
                if (col >= 0 && y < line + cell && ready()) {
                    if (view != View.INVENTORY) returnView = view;
                    selected = slot;
                    candidate = col;
                    changeView(View.INVENTORY);
                    return true;
                }
            }
        }
        if (view == View.INVENTORY && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            int index = inventorySlotAt(x, y);
            if (index >= 0) {
                var stack = inventoryStack(index);
                if (ready() && canChoose(stack)) {
                    var gun = minecraft.level == null ? null : TaczEquipment.capture(stack, minecraft.level.registryAccess());
                    choose(itemId(stack), gun);
                }
                return true;
            }
        }
        return false;
    }

    private int cellAt(double x) {
        if (x < px(gridX)) return -1;
        int relative = (int)(x - px(gridX)), index = relative / slotStride;
        return index < COUNT && relative % slotStride < cell ? index : -1;
    }

    private int inventorySlotAt(double mouseX, double mouseY) {
        int x = (int)Math.floor(mouseX - px(inventoryX()));
        int y = (int)Math.floor(mouseY - top);
        if (x < 0 || x >= INVENTORY_COLUMNS * inventoryStride || x % inventoryStride >= inventoryStride - 1) return -1;
        int column = x / inventoryStride;
        if (overInventoryRow(y, inventoryY(), 3)) {
            return HOTBAR + (y - inventoryY()) / inventoryStride * INVENTORY_COLUMNS + column;
        }
        if (overInventoryRow(y, hotbarY(), 1)) return column;
        if (column < WORN.length && overInventoryRow(y, wornY(), 1)) return Inventory.INVENTORY_SIZE + column;
        return -1;
    }

    private boolean overInventoryRow(int y, int start, int rows) {
        int offset = y - start;
        return offset >= 0 && offset < rows * inventoryStride && offset % inventoryStride < inventoryStride - 1;
    }

    private ItemStack inventoryStack(int index) {
        if (minecraft.player == null) return ItemStack.EMPTY;
        if (index < Inventory.INVENTORY_SIZE) return minecraft.player.getInventory().getItem(index);
        return minecraft.player.getItemBySlot(WORN[index - Inventory.INVENTORY_SIZE]);
    }

    private static String itemId(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private boolean canChoose(ItemStack stack) {
        return !stack.isEmpty() && CrowdEquipmentRender.fits(selected, CrowdEquipmentRender.naturalSlot(stack.getItem()))
                && CrowdLoadouts.validItemId(itemId(stack));
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        boolean typing = getFocused() instanceof UiValue value && value.editing();
        if (key == GLFW.GLFW_KEY_DELETE && !typing && ready()) {
            if (view == View.INVENTORY) {
                choose(CrowdLoadouts.EMPTY);
                ToolSounds.deleted();
                return true;
            } else if (view == View.RATIOS) {
                update(List.of());
                ToolSounds.deleted();
                return true;
            }
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && view != View.OVERVIEW && !typing) {
            backView();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override protected void drawContent(GuiGraphics graphics, int mouseX, int mouseY, float tick) {
        boolean editable = ready();
        UiKit.text(graphics, tr("equipment.slots"), px(11), py(28), UiTheme.muted);
        UiKit.listBox(graphics, px(sideX), py(sideY), sideW, panelH - sideY - UiMetrics.PAD);
        for (var slot : SLOTS) drawRow(graphics, slot, mouseX, mouseY);
        UiKit.text(graphics, UiKit.ellipsis(font, tr("equipment.grid_tip"), sideX - 15), px(11), py(panelH - 16), UiTheme.muted);

        if (!editable) {
            UiKit.text(graphics, tr("equipment.unavailable"), px(sideX + 7), py(sideY + 12), UiTheme.muted);
        } else if (view == View.OVERVIEW) {
            try (var clip = UiScissor.push(graphics, px(sideX + 2), py(sideY + 2), Math.max(0, sideW - 4), Math.max(0, panelH - sideY - 13))) {
                UiKit.text(graphics, UiKit.ellipsis(font, tr("equipment.each_total"), Math.max(0, sideW - 16)), px(sideX + 8), py(sideY + 10), accent);
                var lines = font.split(Component.literal(tr("equipment.overview")), Math.max(24, sideW - 17));
                for (int i = 0; i < lines.size(); i++) {
                    graphics.drawString(font, lines.get(i), px(sideX + 8), py(sideY + 29 + 12 * i), UiTheme.muted, false);
                }
            }
        } else {
            String label = tr("equipment." + selected.name().toLowerCase(Locale.ROOT));
            String title = view == View.INVENTORY ? tr("equipment.inventory", label) : tr("equipment.ratios", label);
            UiKit.text(graphics, UiKit.ellipsis(font, title, sideW - 31), px(sideX + 7), py(sideY + 8), accent);
        }
        if (view == View.RATIOS) drawRatios(graphics, editable);
        else if (view == View.INVENTORY) drawInventory(graphics, mouseX, mouseY, editable);
    }

    private void drawRow(GuiGraphics graphics, CrowdLoadouts.Slot slot, int mouseX, int mouseY) {
        int y = py(gridY + slot.ordinal() * rowStride);
        boolean selectedRow = view != View.OVERVIEW && selected == slot;
        boolean hovered = mouseX >= px(8) && mouseX < px(sideX - 4) && mouseY >= y - 1 && mouseY < y + rowStride - 1;
        var choices = shown(slot);
        int rowWidth = gridX + slotStride * COUNT - 10;
        if (selectedRow || hovered) UiKit.fillA(graphics, px(8), y - 2, rowWidth, rowStride, accent, selectedRow ? 55 : 25);
        if (target != null && !own(slot).isEmpty()) UiKit.fill(graphics, px(7), y + (cell - 6) / 2, 2, 6, UiTheme.alpha(accent, 220));
        UiKit.text(graphics, UiKit.ellipsis(font, tr("equipment." + slot.name().toLowerCase(Locale.ROOT)), gridX - 15),
                px(11), y + (cell - 8) / 2, selectedRow ? accent : UiTheme.text);
        int end = slotStride * COUNT - 3;
        int at = 0, total = 0;
        UiKit.fill(graphics, px(gridX), y + cell + 1, end, 2, UiTheme.alpha(UiTheme.shade, 200));
        for (int i = 0; i < COUNT; i++) {
            int x = px(gridX + i * slotStride);
            UiKit.field(graphics, x, y, cell, cell, UiTheme.field);
            if (!choices.isEmpty()) {
                var choice = CrowdLoadouts.cell(choices, i);
                itemIcon(graphics, CrowdEquipmentRender.item(choice), x, y, cell, COLORS[i]);
                total += choice.percent();
                int stop = total * end / 100;
                if (stop > at) UiKit.fill(graphics, px(gridX) + at, y + cell + 1, stop - at, 2, UiTheme.alpha(COLORS[i], 235));
                at = stop;
            }
            if (selectedRow && view == View.INVENTORY && candidate == i || mouseX >= x && mouseX < x + cell && mouseY >= y && mouseY < y + cell) {
                graphics.renderOutline(x, y, cell, cell, UiTheme.alpha(accent, 235));
            }
        }
    }

    private void drawRatios(GuiGraphics graphics, boolean editable) {
        var row = shown(selected);
        for (int i = 0; i < values.size(); i++) {
            var option = CrowdLoadouts.cell(row, i);
            var field = values.get(i);
            field.visible = editable;
            field.lock(!editable, tr("equipment.unavailable"));
            if (!field.visible) continue;
            int y = py(ratioY(i));
            var stack = CrowdEquipmentRender.item(option);
            UiKit.fill(graphics, px(sideX + 6), y + 3, 2, 8, UiTheme.alpha(COLORS[i], 255));
            itemIcon(graphics, stack, px(sideX + 9), y - 1, 16, COLORS[i]);
            String name = itemName(stack, option.item());
            UiKit.text(graphics, UiKit.ellipsis(font, name, sideW - 82), px(sideX + 28), y + 3, UiTheme.text);
            UiKit.text(graphics, "%", px(sideX + sideW - 11), y + 3, UiTheme.muted);
        }
        if (restore != null) restore.visible = editable && !own(selected).isEmpty();
        String message = target != null && own(selected).isEmpty() ? tr("equipment.inherited")
                : row.isEmpty() ? tr("equipment.original") : tr("equipment.total");
        if (editable) UiKit.text(graphics, UiKit.ellipsis(font, message, sideW - 14), px(sideX + 7),
                py(restore != null && restore.visible ? panelH - 40 : panelH - 23), UiTheme.muted);
    }

    private void drawInventory(GuiGraphics graphics, int mouseX, int mouseY, boolean editable) {
        clear.lock(!editable, tr("equipment.unavailable"));
        int hovered = inventorySlotAt(mouseX, mouseY);
        for (int index = HOTBAR; index < Inventory.INVENTORY_SIZE; index++) {
            int position = index - HOTBAR;
            drawInventoryCell(graphics, index, position % INVENTORY_COLUMNS,
                    inventoryY() + position / INVENTORY_COLUMNS * inventoryStride, hovered);
        }
        for (int i = 0; i < HOTBAR; i++) drawInventoryCell(graphics, i, i, hotbarY(), hovered);
        UiKit.text(graphics, tr("equipment.worn"), px(inventoryX()), py(wornY() - 10), UiTheme.muted);
        for (int i = 0; i < WORN.length; i++) drawInventoryCell(graphics, Inventory.INVENTORY_SIZE + i, i, wornY(), hovered);
    }

    private void drawInventoryCell(GuiGraphics graphics, int index, int column, int localY, int hovered) {
        int x = px(inventoryX() + column * inventoryStride), y = py(localY);
        int size = inventoryStride - 1;
        UiKit.field(graphics, x, y, size, size, UiTheme.field);
        var stack = inventoryStack(index);
        if (stack.isEmpty()) return;
        itemIcon(graphics, stack, x, y, size, accent);
        boolean compatible = canChoose(stack);
        if (!compatible) graphics.fill(x + 1, y + 1, x + size - 1, y + size - 1, 200, UiTheme.alpha(UiTheme.shade, 155));
        if (hovered == index && compatible) graphics.renderOutline(x, y, size, size, UiTheme.alpha(accent, 235));
    }

    private static String itemName(ItemStack stack, String id) {
        return stack == null ? id : stack.isEmpty() ? tr("equipment.empty") : stack.getHoverName().getString();
    }

    private static void itemIcon(GuiGraphics graphics, ItemStack stack, int x, int y, int size, int tint) {
        if (stack == null || stack.isEmpty()) {
            UiKit.textCenter(graphics, stack == null ? "?" : "−", x + size / 2, y + (size - 8) / 2, tint);
            return;
        }
        int available = Math.min(16, size - 2);
        graphics.pose().pushPose();
        graphics.pose().translate(x + (size - available) / 2f, y + (size - available) / 2f, 0);
        graphics.pose().scale(available / 16f, available / 16f, 1);
        graphics.renderItem(stack, 0, 0);
        graphics.pose().popPose();
    }

    @Override protected void drawOverlay(GuiGraphics graphics, int mouseX, int mouseY) {
        if (view == View.INVENTORY) {
            int index = inventorySlotAt(mouseX, mouseY);
            if (index >= 0) {
                var stack = inventoryStack(index);
                if (!stack.isEmpty() && canChoose(stack)) {
                    graphics.renderTooltip(font, stack, mouseX, mouseY);
                } else if (!stack.isEmpty()) {
                    graphics.renderComponentTooltip(font, List.of(stack.getHoverName(),
                            Component.literal(tr("equipment.incompatible")).withStyle(net.minecraft.ChatFormatting.GRAY)), mouseX, mouseY);
                }
                return;
            }
        }
        int col = cellAt(mouseX);
        if (col < 0) return;
        for (var slot : SLOTS) {
            int y = py(gridY + slot.ordinal() * rowStride);
            if (mouseY < y || mouseY >= y + cell) continue;
            var row = shown(slot);
            if (row.isEmpty()) {
                graphics.renderTooltip(font, Component.literal(tr("equipment.pick_tip")), mouseX, mouseY);
            } else {
                var option = CrowdLoadouts.cell(row, col);
                var stack = CrowdEquipmentRender.item(option);
                graphics.renderTooltip(font, Component.literal(itemName(stack, option.item()) + "  " + option.percent() + "%"), mouseX, mouseY);
            }
            return;
        }
    }
}
