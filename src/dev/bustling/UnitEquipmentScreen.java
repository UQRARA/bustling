package dev.bustling;

import static dev.bustling.Texts.tr;

import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/**
 * Single-Person Squad Equipment Panel (单人装备界面，无百分比随机池).
 * Left: live 3D character preview wearing equipped armor/weapons + 6 direct 1-item slots.
 * Right: player inventory, hotbar, and worn armor click-to-equip picker.
 */
final class UnitEquipmentScreen extends UiScreen {
    private static final int INVENTORY_COLUMNS = 9;
    private static final int HOTBAR = INVENTORY_COLUMNS;
    private static final EquipmentSlot[] WORN = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.OFFHAND
    };
    private static final CrowdLoadouts.Slot[] SLOT_ORDER = {
            CrowdLoadouts.Slot.HEAD, CrowdLoadouts.Slot.CHEST, CrowdLoadouts.Slot.LEGS,
            CrowdLoadouts.Slot.FEET, CrowdLoadouts.Slot.MAINHAND, CrowdLoadouts.Slot.OFFHAND
    };

    private final Screen parent;
    private final CrowdData.Emitter.MobWeight previewMob;
    private final String previewSeed;
    private final Supplier<CrowdLoadouts.Profile> getter;
    private final Consumer<CrowdLoadouts.Profile> setter;

    private CrowdLoadouts.Slot selected = CrowdLoadouts.Slot.MAINHAND;
    private int leftX, leftY, leftW, leftH;
    private int previewX, previewY, previewW, previewH;
    private int slotColX, slotStartY, slotCell, slotStride;
    private int sideX, sideY, sideW, sideH, inventoryStride;
    private boolean previewFailed;

    UnitEquipmentScreen(Screen parent, String unitName, CrowdData.Emitter.MobWeight previewMob, String previewSeed,
                        Supplier<CrowdLoadouts.Profile> getter, Consumer<CrowdLoadouts.Profile> setter) {
        super(tr("unit_equip.title", unitName == null || unitName.isBlank() ? tr("jurisdiction.squad_generic") : unitName));
        this.parent = parent;
        this.previewMob = previewMob;
        this.previewSeed = previewSeed == null ? "unit-preview" : previewSeed;
        this.getter = getter;
        this.setter = setter;
    }

    @Override protected Screen parentScreen() { return parent; }
    @Override protected int nominalWidth() { return 388; }
    @Override protected int nominalHeight() { return 236; }
    @Override protected boolean hasSettingsShortcut() { return false; }
    @Override protected boolean showReset() { return false; }
    @Override protected int accentColor() { return 0xF59E0B; }
    @Override protected int titleIcon() { return UiIcons.EQUIPMENT; }
    @Override protected String backgroundMode() { return "edit"; }

    @Override public void removed() {
        if (previewMob != null && YsmClientModels.isModelRow(previewMob.id)) {
            YsmClientModels.releasePreview("unit-equip-ysm");
        }
        super.removed();
    }

    @Override protected void buildWidgets() {
        leftX = 9;
        leftY = 30;
        leftW = Math.clamp(panelW * 41 / 100, 136, 162);
        leftH = panelH - leftY - 10;

        slotCell = Math.clamp((leftH - 20) / 6 - 3, 15, 22);
        slotStride = slotCell + 3;
        slotColX = leftX + leftW - slotCell - 6;
        slotStartY = leftY + Math.max(6, (leftH - SLOT_ORDER.length * slotStride) / 2);

        previewX = leftX + 4;
        previewY = leftY + 4;
        previewW = Math.max(48, slotColX - previewX - 6);
        previewH = leftH - 8;

        sideX = leftX + leftW + 8;
        sideY = 30;
        sideW = panelW - sideX - 9;
        sideH = panelH - sideY - 10;

        int invW = (sideW - 14) / INVENTORY_COLUMNS;
        int invH = (sideH - 72) / 5;
        inventoryStride = Math.clamp(Math.min(invW, invH), 10, 18);

        int btnY = py(sideY + sideH - 22);
        int gap = 4;
        int bw = (sideW - 14 - gap * 2) / 3;
        int lastW = sideW - 14 - (bw + gap) * 2;
        addRenderableWidget(new UiButton(px(sideX + 7), btnY, bw, 16,
                tr("unit_equip.clear_slot"), -1, UiButton.Style.BUTTON, this::clearSelectedSlot)
                .accent(0x94A3B8));
        addRenderableWidget(new UiButton(px(sideX + 7 + bw + gap), btnY, bw, 16,
                tr("unit_equip.clear_all"), -1, UiButton.Style.BUTTON, this::clearAllSlots)
                .accent(0xF43F5E));
        addRenderableWidget(new UiButton(px(sideX + 7 + (bw + gap) * 2), btnY, lastW, 16,
                tr("unit_equip.done"), -1, UiButton.Style.BUTTON, this::onClose)
                .accent(0x34D399));
    }

    private CrowdLoadouts.Profile currentProfile() {
        return getter == null ? null : getter.get();
    }

    private void applyProfile(CrowdLoadouts.Profile next) {
        if (setter != null) setter.accept(next);
    }

    private void clearSelectedSlot() {
        CrowdLoadouts.Profile cur = currentProfile();
        CrowdLoadouts.Profile next = CrowdLoadouts.withSingleItem(cur, selected, CrowdLoadouts.EMPTY, null);
        if (!java.util.Objects.equals(cur, next)) {
            applyProfile(next);
            ToolSounds.remove();
        }
    }

    private void clearAllSlots() {
        if (currentProfile() != null) {
            applyProfile(null);
            ToolSounds.deleted();
        }
    }

    private void equipStack(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        if (!CrowdLoadouts.validItemId(id)) return;
        if (!CrowdEquipmentRender.fits(selected, CrowdEquipmentRender.naturalSlot(stack.getItem()))) return;
        var gun = minecraft != null && minecraft.level != null
                ? TaczEquipment.capture(stack, minecraft.level.registryAccess()) : null;
        CrowdLoadouts.Profile next = CrowdLoadouts.withSingleItem(currentProfile(), selected, id, gun);
        applyProfile(next);
        ToolSounds.commit();
    }

    private int inventoryX() { return sideX + (sideW - INVENTORY_COLUMNS * inventoryStride) / 2; }
    private int inventoryY() { return sideY + 23; }
    private int hotbarY() { return inventoryY() + 3 * inventoryStride + 5; }
    private int wornY() { return hotbarY() + inventoryStride + 14; }

    private int inventorySlotAt(double mouseX, double mouseY) {
        int x = (int) Math.floor(mouseX - px(inventoryX()));
        int y = (int) Math.floor(mouseY - top);
        if (x < 0 || x >= INVENTORY_COLUMNS * inventoryStride || x % inventoryStride >= inventoryStride - 1) return -1;
        int col = x / inventoryStride;
        if (overRow(y, inventoryY(), 3)) return HOTBAR + (y - inventoryY()) / inventoryStride * INVENTORY_COLUMNS + col;
        if (overRow(y, hotbarY(), 1)) return col;
        if (col < WORN.length && overRow(y, wornY(), 1)) return Inventory.INVENTORY_SIZE + col;
        return -1;
    }

    private boolean overRow(int y, int start, int rows) {
        int off = y - start;
        return off >= 0 && off < rows * inventoryStride && off % inventoryStride < inventoryStride - 1;
    }

    private ItemStack inventoryStack(int index) {
        if (minecraft == null || minecraft.player == null) return ItemStack.EMPTY;
        if (index < Inventory.INVENTORY_SIZE) return minecraft.player.getInventory().getItem(index);
        return minecraft.player.getItemBySlot(WORN[index - Inventory.INVENTORY_SIZE]);
    }

    private boolean canEquip(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return CrowdEquipmentRender.fits(selected, CrowdEquipmentRender.naturalSlot(stack.getItem()))
                && CrowdLoadouts.validItemId(id);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;

        // Check 6 single-person slots on left pane
        for (int i = 0; i < SLOT_ORDER.length; i++) {
            int sx = px(slotColX), sy = py(slotStartY + i * slotStride);
            if (x >= sx && x < sx + slotCell && y >= sy && y < sy + slotCell) {
                CrowdLoadouts.Slot slot = SLOT_ORDER[i];
                selected = slot;
                if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                    clearSelectedSlot();
                } else {
                    ToolSounds.step(true);
                }
                return true;
            }
        }

        // Check player inventory / hotbar / worn armor grid on right pane
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            int idx = inventorySlotAt(x, y);
            if (idx >= 0) {
                ItemStack stack = inventoryStack(idx);
                if (canEquip(stack)) {
                    equipStack(stack);
                } else {
                    ToolSounds.step(false);
                }
                return true;
            }
        }
        return false;
    }

    @Override protected void drawContent(GuiGraphics g, int mouseX, int mouseY, float tick) {
        CrowdLoadouts.Profile profile = currentProfile();

        // Left pane: 3D preview box + 6 direct slots
        UiKit.listBox(g, px(leftX), py(leftY), leftW, leftH);
        g.fill(px(previewX), py(previewY), px(previewX + previewW), py(previewY + previewH), 0xff111a24);
        g.renderOutline(px(previewX), py(previewY), previewW, previewH, 0xff283b4f);
        drawLivePreview(g, profile, px(previewX), py(previewY), previewW, previewH);

        // 6 direct single-item slots
        for (int i = 0; i < SLOT_ORDER.length; i++) {
            CrowdLoadouts.Slot slot = SLOT_ORDER[i];
            int sx = px(slotColX), sy = py(slotStartY + i * slotStride);
            boolean isSel = slot == selected;
            boolean hov = mouseX >= sx && mouseX < sx + slotCell && mouseY >= sy && mouseY < sy + slotCell;
            g.fill(sx, sy, sx + slotCell, sy + slotCell, isSel ? 0xff2b3d52 : hov ? 0xff223244 : 0xff16212e);
            g.renderOutline(sx, sy, slotCell, slotCell, isSel ? 0xfff59e0b : hov ? 0xff607d9b : 0xff2c3f54);

            var choice = CrowdLoadouts.singleChoice(profile, slot);
            ItemStack stack = choice == null ? ItemStack.EMPTY : CrowdEquipmentRender.item(choice);
            if (stack != null && !stack.isEmpty()) {
                drawScaledItem(g, stack, sx + 1, sy + 1, slotCell - 2);
            } else {
                String tag = shortSlotTag(slot);
                g.drawString(font, tag, sx + (slotCell - font.width(tag)) / 2, sy + (slotCell - 7) / 2, 0xff5a7088, false);
            }
        }

        // Right pane: Player inventory click-to-equip picker
        UiKit.listBox(g, px(sideX), py(sideY), sideW, sideH);
        String slotName = tr("equipment." + selected.name().toLowerCase(Locale.ROOT));
        UiKit.text(g, UiKit.ellipsis(font, tr("unit_equip.pick_for", slotName), sideW - 14),
                px(sideX + 7), py(sideY + 7), 0xfffcd34d);
        drawInventoryGrid(g, mouseX, mouseY);
    }

    private void drawLivePreview(GuiGraphics g, CrowdLoadouts.Profile profile, int x, int y, int w, int h) {
        if (previewMob == null || previewFailed) {
            UiKit.textCenter(g, tr("edit.no_preview"), x + w / 2, y + h / 2 - 4, UiTheme.dim);
            return;
        }
        long now = System.currentTimeMillis();
        float spin = 20f + (now % 7200L) * (360f / 7200f);
        double cx = x + w / 2.0;
        double floor = y + h - 10.0;
        g.flush();
        try (var clip = UiScissor.push(g, x + 1, y + 1, Math.max(0, w - 2), Math.max(0, h - 2))) {
            renderUnitModel(g, previewMob, previewSeed, "unit-equip-ysm", 0, profile, cx, floor, w, h, spin, now);
        } catch (RuntimeException | LinkageError err) {
            previewFailed = true;
        }
    }

    static boolean renderUnitModel(GuiGraphics g, CrowdData.Emitter.MobWeight mob, String seed,
                                   String ysmProxyKey, int ysmSlot, CrowdLoadouts.Profile profile,
                                   double cx, double floor, int boxW, int boxH, float spin, long now) {
        if (mob == null) return false;
        if (AppearanceModes.isDefault(mob) || SkinPackFiles.isPackRow(mob.id)) {
            SkinLibrary.Skin skin = ClientSkinPacks.pickSkin(mob, seed == null ? "squad" : seed, 0);
            if (skin == null) return false;
            float scale = Math.clamp(Math.min(boxW * 0.44f, (boxH - 12) * 0.44f), 14f, 34f);
            ModelPreview.skin(g, skin, profile, cx, floor, scale, spin);
            return true;
        }
        Entity entity = YsmClientModels.isModelRow(mob.id)
                ? YsmClientModels.instance(ysmProxyKey, ysmSlot, mob.id, "")
                : AppearanceModes.preview(mob);
        if (entity == null) return false;
        float entH = Math.max(0.75f, entity.getBbHeight());
        float entW = Math.max(0.55f, entity.getBbWidth());
        float scale = Math.clamp(Math.min((boxH - 16) / (entH * 1.18f), (boxW - 10) / (entW * 1.65f)), 10f, 30f);
        ModelPreview.entity(g, entity, profile, cx, floor, scale, spin, now);
        return true;
    }

    private void drawInventoryGrid(GuiGraphics g, int mouseX, int mouseY) {
        int cell = inventoryStride - 1;
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < INVENTORY_COLUMNS; col++) {
                drawInvCell(g, px(inventoryX() + col * inventoryStride), py(inventoryY() + row * inventoryStride),
                        cell, HOTBAR + row * INVENTORY_COLUMNS + col, mouseX, mouseY);
            }
        }
        for (int col = 0; col < INVENTORY_COLUMNS; col++) {
            drawInvCell(g, px(inventoryX() + col * inventoryStride), py(hotbarY()), cell, col, mouseX, mouseY);
        }
        UiKit.text(g, tr("equipment.worn"), px(inventoryX()), py(wornY() - 10), UiTheme.muted);
        for (int col = 0; col < WORN.length; col++) {
            drawInvCell(g, px(inventoryX() + col * inventoryStride), py(wornY()),
                    cell, Inventory.INVENTORY_SIZE + col, mouseX, mouseY);
        }
    }

    private void drawInvCell(GuiGraphics g, int x, int y, int size, int index, int mouseX, int mouseY) {
        ItemStack stack = inventoryStack(index);
        boolean usable = canEquip(stack);
        boolean hov = mouseX >= x && mouseX < x + size && mouseY >= y && mouseY < y + size;
        g.fill(x, y, x + size, y + size, hov && usable ? 0xff294257 : 0xff16212e);
        if (!stack.isEmpty()) {
            drawScaledItem(g, stack, x, y, size);
            if (!usable) g.fill(x, y, x + size, y + size, 0xaa0d141d);
        }
        if (hov) g.renderOutline(x, y, size, size, usable ? 0xfff59e0b : 0xff475569);
    }

    static void drawScaledItem(GuiGraphics g, ItemStack stack, int x, int y, int size) {
        if (stack == null || stack.isEmpty()) return;
        float s = Math.min(1f, size / 16f);
        float ox = x + (size - 16f * s) * 0.5f;
        float oy = y + (size - 16f * s) * 0.5f;
        var pose = g.pose();
        pose.pushPose();
        try {
            pose.translate(ox, oy, 0);
            pose.scale(s, s, 1f);
            g.renderFakeItem(stack, 0, 0);
        } finally {
            pose.popPose();
        }
    }

    private static String shortSlotTag(CrowdLoadouts.Slot slot) {
        return switch (slot) {
            case HEAD -> tr("unit_equip.tag_head");
            case CHEST -> tr("unit_equip.tag_chest");
            case LEGS -> tr("unit_equip.tag_legs");
            case FEET -> tr("unit_equip.tag_feet");
            case MAINHAND -> tr("unit_equip.tag_main");
            case OFFHAND -> tr("unit_equip.tag_off");
        };
    }

    @Override protected void drawTooltips(GuiGraphics g, int mouseX, int mouseY) {
        CrowdLoadouts.Profile profile = currentProfile();
        for (int i = 0; i < SLOT_ORDER.length; i++) {
            CrowdLoadouts.Slot slot = SLOT_ORDER[i];
            int sx = px(slotColX), sy = py(slotStartY + i * slotStride);
            if (mouseX >= sx && mouseX < sx + slotCell && mouseY >= sy && mouseY < sy + slotCell) {
                var choice = CrowdLoadouts.singleChoice(profile, slot);
                ItemStack stack = choice == null ? ItemStack.EMPTY : CrowdEquipmentRender.item(choice);
                String slotName = tr("equipment." + slot.name().toLowerCase(Locale.ROOT));
                if (stack != null && !stack.isEmpty()) {
                    UiKit.tooltip(g, slotName + " · " + stack.getHoverName().getString() + "\n" + tr("unit_equip.slot_clear_hint"), mouseX, mouseY);
                } else {
                    UiKit.tooltip(g, slotName + " · " + tr("unit_equip.slot_empty_hint"), mouseX, mouseY);
                }
                return;
            }
        }
        int idx = inventorySlotAt(mouseX, mouseY);
        if (idx >= 0) {
            ItemStack stack = inventoryStack(idx);
            if (!stack.isEmpty()) {
                g.renderTooltip(font, stack, mouseX, mouseY);
                return;
            }
        }
        super.drawTooltips(g, mouseX, mouseY);
    }
}
