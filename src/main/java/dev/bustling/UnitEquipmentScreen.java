package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.bustling.CrowdLoadouts.Slot;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

final class UnitEquipmentScreen extends UiScreen {
    private static final int INVENTORY_COLUMNS = 9;
    private static final int HOTBAR = 9;
    private static final EquipmentSlot[] WORN = new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.OFFHAND};
    static final CrowdLoadouts.Slot[] SLOT_ORDER = new CrowdLoadouts.Slot[]{Slot.HEAD, Slot.CHEST, Slot.LEGS, Slot.FEET, Slot.MAINHAND, Slot.OFFHAND};
    final Screen parent;
    final CrowdData.Emitter.MobWeight previewMob;
    final String previewSeed;
    final Supplier<CrowdLoadouts.Profile> getter;
    final Consumer<CrowdLoadouts.Profile> setter;
    CrowdLoadouts.Slot selected = Slot.MAINHAND;
    int leftX;
    int leftY;
    int leftW;
    int leftH;
    int previewX;
    int previewY;
    int previewW;
    int previewH;
    int slotColX;
    int slotStartY;
    int slotCell;
    int slotStride;
    int sideX;
    int sideY;
    int sideW;
    int sideH;
    int inventoryStride;
    boolean previewFailed;

    UnitEquipmentScreen(Screen var1, String var2, CrowdData.Emitter.MobWeight var3, String var4, Supplier<CrowdLoadouts.Profile> var5, Consumer<CrowdLoadouts.Profile> var6) {
        super(Texts.tr("unit_equip.title", new Object[]{var2 != null && !var2.isBlank() ? var2 : Texts.tr("jurisdiction.squad_generic")}));
        this.parent = var1;
        this.previewMob = var3;
        this.previewSeed = var4 == null ? "unit-preview" : var4;
        this.getter = var5;
        this.setter = var6;
    }

    protected Screen parentScreen() {
        return this.parent;
    }

    protected int nominalWidth() {
        return 388;
    }

    protected int orig$nominalHeight() {
        return 236;
    }

    protected boolean hasSettingsShortcut() {
        return false;
    }

    protected boolean showReset() {
        return false;
    }

    protected int accentColor() {
        return 16096779;
    }

    protected int titleIcon() {
        return 45;
    }

    protected String backgroundMode() {
        return "edit";
    }

    public void removed() {
        if (this.previewMob != null && YsmClientModels.isModelRow(this.previewMob.id)) {
            YsmClientModels.releasePreview("unit-equip-ysm");
        }

        super.removed();
    }

    protected void orig$buildWidgets() {
        this.leftX = 9;
        this.leftY = 30;
        this.leftW = Compat1201.clamp((long)(this.panelW * 41 / 100), 136, 162);
        this.leftH = this.panelH - this.leftY - 10;
        this.slotCell = Compat1201.clamp((long)((this.leftH - 20) / 6 - 3), 15, 22);
        this.slotStride = this.slotCell + 3;
        this.slotColX = this.leftX + this.leftW - this.slotCell - 6;
        this.slotStartY = this.leftY + Math.max(6, (this.leftH - SLOT_ORDER.length * this.slotStride) / 2);
        this.previewX = this.leftX + 4;
        this.previewY = this.leftY + 4;
        this.previewW = Math.max(48, this.slotColX - this.previewX - 6);
        this.previewH = this.leftH - 8;
        this.sideX = this.leftX + this.leftW + 8;
        this.sideY = 30;
        this.sideW = this.panelW - this.sideX - 9;
        this.sideH = this.panelH - this.sideY - 10;
        int var1 = (this.sideW - 14) / 9;
        int var2 = (this.sideH - 72) / 5;
        this.inventoryStride = Compat1201.clamp((long)Math.min(var1, var2), 10, 18);
        int var3 = this.py(this.sideY + this.sideH - 22);
        byte var4 = 4;
        int var5 = (this.sideW - 14 - var4 * 2) / 3;
        int var6 = this.sideW - 14 - (var5 + var4) * 2;
        this.addRenderableWidget((new UiButton(this.px(this.sideX + 7), var3, var5, 16, Texts.tr("unit_equip.clear_slot"), -1, UiButton.Style.BUTTON, this::clearSelectedSlot)).accent(9741240));
        this.addRenderableWidget((new UiButton(this.px(this.sideX + 7 + var5 + var4), var3, var5, 16, Texts.tr("unit_equip.clear_all"), -1, UiButton.Style.BUTTON, this::clearAllSlots)).accent(16007006));
        this.addRenderableWidget((new UiButton(this.px(this.sideX + 7 + (var5 + var4) * 2), var3, var6, 16, Texts.tr("unit_equip.done"), -1, UiButton.Style.BUTTON, this::onClose)).accent(3462041));
    }

    CrowdLoadouts.Profile currentProfile() {
        return this.getter == null ? null : (CrowdLoadouts.Profile)this.getter.get();
    }

    private void applyProfile(CrowdLoadouts.Profile var1) {
        if (this.setter != null) {
            this.setter.accept(var1);
            CrowdPresence.markInteractiveEdit();
        }

    }

    void clearSelectedSlot() {
        CrowdLoadouts.Profile var1 = this.currentProfile();
        CrowdLoadouts.Profile var2 = CrowdLoadouts.withSingleItem(var1, this.selected, "minecraft:air", (CrowdLoadouts.Gun)null);
        if (!Objects.equals(var1, var2)) {
            this.applyProfile(var2);
            ToolSounds.remove();
        }

    }

    void orig$clearAllSlots() {
        if (this.currentProfile() != null) {
            this.applyProfile((CrowdLoadouts.Profile)null);
            ToolSounds.deleted();
        }

    }

    private void equipStack(ItemStack var1) {
        if (var1 != null && !var1.isEmpty()) {
            String var2 = BuiltInRegistries.ITEM.getKey(var1.getItem()).toString();
            if (CrowdLoadouts.validItemId(var2)) {
                if (CrowdEquipmentRender.fits(this.selected, CrowdEquipmentRender.naturalSlot(var1.getItem()))) {
                    CrowdLoadouts.Gun var3 = this.minecraft != null && this.minecraft.level != null ? TaczEquipment.capture(var1, this.minecraft.level.registryAccess()) : null;
                    CrowdLoadouts.Profile var4 = CrowdLoadouts.withSingleItem(this.currentProfile(), this.selected, var2, var3);
                    this.applyProfile(var4);
                    ToolSounds.commit();
                }
            }
        }
    }

    private int inventoryX() {
        return this.sideX + (this.sideW - 9 * this.inventoryStride) / 2;
    }

    private int inventoryY() {
        return this.sideY + 23;
    }

    private int hotbarY() {
        return this.inventoryY() + 3 * this.inventoryStride + UiMetrics.GAP_TIGHT;
    }

    int wornY() {
        return this.hotbarY() + this.inventoryStride + 14;
    }

    private int inventorySlotAt(double var1, double var3) {
        int var5 = (int)Math.floor(var1 - (double)this.px(this.inventoryX()));
        int var6 = (int)Math.floor(var3 - (double)this.top);
        if (var5 >= 0 && var5 < 9 * this.inventoryStride && var5 % this.inventoryStride < this.inventoryStride - 1) {
            int var7 = var5 / this.inventoryStride;
            if (this.overRow(var6, this.inventoryY(), 3)) {
                return 9 + (var6 - this.inventoryY()) / this.inventoryStride * 9 + var7;
            } else if (this.overRow(var6, this.hotbarY(), 1)) {
                return var7;
            } else {
                return var7 < WORN.length && this.overRow(var6, this.wornY(), 1) ? 36 + var7 : -1;
            }
        } else {
            return -1;
        }
    }

    private boolean overRow(int var1, int var2, int var3) {
        int var4 = var1 - var2;
        return var4 >= 0 && var4 < var3 * this.inventoryStride && var4 % this.inventoryStride < this.inventoryStride - 1;
    }

    ItemStack inventoryStack(int var1) {
        if (this.minecraft != null && this.minecraft.player != null) {
            return var1 < 36 ? this.minecraft.player.getInventory().getItem(var1) : this.minecraft.player.getItemBySlot(WORN[var1 - 36]);
        } else {
            return ItemStack.EMPTY;
        }
    }

    boolean canEquip(ItemStack var1) {
        if (var1 != null && !var1.isEmpty()) {
            String var2 = BuiltInRegistries.ITEM.getKey(var1.getItem()).toString();
            return CrowdEquipmentRender.fits(this.selected, CrowdEquipmentRender.naturalSlot(var1.getItem())) && CrowdLoadouts.validItemId(var2);
        } else {
            return false;
        }
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_DELETE) {
            this.clearSelectedSlot();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    public boolean orig$mouseClicked(double var1, double var3, int var5) {
        if (super.mouseClicked(var1, var3, var5)) {
            return true;
        } else {
            for(int var6 = 0; var6 < SLOT_ORDER.length; ++var6) {
                int var7 = this.px(this.slotColX);
                int var8 = this.py(this.slotStartY + var6 * this.slotStride);
                if (var1 >= (double)var7 && var1 < (double)(var7 + this.slotCell) && var3 >= (double)var8 && var3 < (double)(var8 + this.slotCell)) {
                    CrowdLoadouts.Slot var9 = SLOT_ORDER[var6];
                    this.selected = var9;
                    if (var5 == 1) {
                        this.clearSelectedSlot();
                    } else {
                        ToolSounds.step(true);
                    }

                    return true;
                }
            }

            if (var5 == 0) {
                int var10 = this.inventorySlotAt(var1, var3);
                if (var10 >= 0) {
                    ItemStack var11 = this.inventoryStack(var10);
                    if (this.canEquip(var11)) {
                        this.equipStack(var11);
                    } else {
                        ToolSounds.step(false);
                    }

                    return true;
                }
            }

            return false;
        }
    }

    protected void orig$drawContent(GuiGraphics var1, int var2, int var3, float var4) {
        CrowdLoadouts.Profile var5 = this.currentProfile();
        UiKit.listBox(var1, this.px(this.leftX), this.py(this.leftY), this.leftW, this.leftH);
        var1.fill(this.px(this.previewX), this.py(this.previewY), this.px(this.previewX + this.previewW), this.py(this.previewY + this.previewH), -15656412);
        var1.renderOutline(this.px(this.previewX), this.py(this.previewY), this.previewW, this.previewH, -14140593);
        this.drawLivePreview(var1, var5, this.px(this.previewX), this.py(this.previewY), this.previewW, this.previewH);

        for(int var6 = 0; var6 < SLOT_ORDER.length; ++var6) {
            CrowdLoadouts.Slot var7 = SLOT_ORDER[var6];
            int var8 = this.px(this.slotColX);
            int var9 = this.py(this.slotStartY + var6 * this.slotStride);
            boolean var10 = var7 == this.selected;
            boolean var11 = var2 >= var8 && var2 < var8 + this.slotCell && var3 >= var9 && var3 < var9 + this.slotCell;
            var1.fill(var8, var9, var8 + this.slotCell, var9 + this.slotCell, var10 ? -13943470 : (var11 ? -14536124 : -15326930));
            var1.renderOutline(var8, var9, this.slotCell, this.slotCell, var10 ? -680437 : (var11 ? -10453605 : -13877420));
            CrowdLoadouts.Choice var12 = CrowdLoadouts.singleChoice(var5, var7);
            ItemStack var13 = var12 == null ? ItemStack.EMPTY : CrowdEquipmentRender.item(var12);
            if (var13 != null && !var13.isEmpty()) {
                drawScaledItem(var1, var13, var8 + 1, var9 + 1, this.slotCell - 2);
            } else {
                String var14 = shortSlotTag(var7);
                var1.drawString(this.font, var14, var8 + (this.slotCell - this.font.width(var14)) / 2, var9 + (this.slotCell - 7) / 2, -10850168, false);
            }
        }

        UiKit.listBox(var1, this.px(this.sideX), this.py(this.sideY), this.sideW, this.sideH);
        String var15 = Texts.tr("equipment." + this.selected.name().toLowerCase(Locale.ROOT));
        UiKit.text(var1, UiKit.ellipsis(this.font, Texts.tr("unit_equip.pick_for", new Object[]{var15}), this.sideW - 14), this.px(this.sideX + 7), this.py(this.sideY + 7), -208051);
        this.drawInventoryGrid(var1, var2, var3);
    }

    private void drawLivePreview(GuiGraphics var1, CrowdLoadouts.Profile var2, int var3, int var4, int var5, int var6) {
        if (this.previewMob != null && !this.previewFailed) {
            long var7 = System.currentTimeMillis();
            float var9 = 20.0F + (float)(var7 % 7200L) * 0.05F;
            double var10 = (double)var3 + (double)var5 / 2.0D;
            double var12 = (double)(var4 + var6) - 10.0D;
            var1.flush();

            try {
                UiScissor.Scope var14 = UiScissor.push(var1, var3 + 1, var4 + 1, Math.max(0, var5 - 2), Math.max(0, var6 - 2));

                try {
                    renderUnitModel(var1, this.previewMob, this.previewSeed, "unit-equip-ysm", 0, var2, var10, var12, var5, var6, var9, var7);
                } catch (Throwable var18) {
                    if (var14 != null) {
                        try {
                            var14.close();
                        } catch (Throwable var17) {
                            var18.addSuppressed(var17);
                        }
                    }

                    throw var18;
                }

                if (var14 != null) {
                    var14.close();
                }
            } catch (LinkageError | RuntimeException var19) {
                this.previewFailed = true;
            }

        } else {
            UiKit.textCenter(var1, Texts.tr("edit.no_preview"), var3 + var5 / 2, var4 + var6 / 2 - 4, UiTheme.dim);
        }
    }

    static boolean renderUnitModel(GuiGraphics var0, CrowdData.Emitter.MobWeight var1, String var2, String var3, int var4, CrowdLoadouts.Profile var5, double var6, double var8, int var10, int var11, float var12, long var13) {
        if (var1 == null) {
            return false;
        } else if (!AppearanceModes.isDefault(var1) && !SkinPackFiles.isPackRow(var1.id)) {
            Entity var19 = YsmClientModels.isModelRow(var1.id) ? YsmClientModels.instance(var3, var4, var1.id, "") : AppearanceModes.preview(var1);
            if (var19 == null) {
                return false;
            } else {
                float var20 = Math.max(0.75F, var19.getBbHeight());
                float var17 = Math.max(0.55F, var19.getBbWidth());
                float var18 = Compat1201.clamp(Math.min((float)(var11 - 16) / (var20 * 1.18F), (float)(var10 - 10) / (var17 * 1.65F)), 10.0F, 30.0F);
                ModelPreview.entity(var0, var19, var5, var6, var8, var18, var12, var13);
                return true;
            }
        } else {
            SkinLibrary.Skin var15 = ClientSkinPacks.pickSkin(var1, var2 == null ? "squad" : var2, 0);
            if (var15 == null) {
                return false;
            } else {
                float var16 = Compat1201.clamp(Math.min((float)var10 * 0.44F, (float)(var11 - 12) * 0.44F), 14.0F, 34.0F);
                ModelPreview.skin(var0, var15, var5, var6, var8, var16, var12);
                return true;
            }
        }
    }

    void drawInventoryGrid(GuiGraphics var1, int var2, int var3) {
        int var4 = this.inventoryStride - 1;

        for(int var5 = 0; var5 < 3; ++var5) {
            for(int var6 = 0; var6 < 9; ++var6) {
                this.drawInvCell(var1, this.px(this.inventoryX() + var6 * this.inventoryStride), this.py(this.inventoryY() + var5 * this.inventoryStride), var4, 9 + var5 * 9 + var6, var2, var3);
            }
        }

        for(int var7 = 0; var7 < 9; ++var7) {
            this.drawInvCell(var1, this.px(this.inventoryX() + var7 * this.inventoryStride), this.py(this.hotbarY()), var4, var7, var2, var3);
        }

        UiKit.text(var1, Texts.tr("equipment.worn"), this.px(this.inventoryX()), this.py(this.wornY() - 10), UiTheme.muted);

        for(int var8 = 0; var8 < WORN.length; ++var8) {
            this.drawInvCell(var1, this.px(this.inventoryX() + var8 * this.inventoryStride), this.py(this.wornY()), var4, 36 + var8, var2, var3);
        }

    }

    private void orig$drawInvCell(GuiGraphics var1, int var2, int var3, int var4, int var5, int var6, int var7) {
        ItemStack var8 = this.inventoryStack(var5);
        boolean var9 = this.canEquip(var8);
        boolean var10 = var6 >= var2 && var6 < var2 + var4 && var7 >= var3 && var7 < var3 + var4;
        var1.fill(var2, var3, var2 + var4, var3 + var4, var10 && var9 ? -14073257 : -15326930);
        if (!var8.isEmpty()) {
            drawScaledItem(var1, var8, var2, var3, var4);
            if (!var9) {
                var1.fill(var2, var3, var2 + var4, var3 + var4, -1441983459);
            }
        }

        if (var10) {
            var1.renderOutline(var2, var3, var4, var4, var9 ? -680437 : -12102295);
        }

    }

    static void drawScaledItem(GuiGraphics var0, ItemStack var1, int var2, int var3, int var4) {
        if (var1 != null && !var1.isEmpty()) {
            float var5 = Math.min(1.0F, (float)var4 / 16.0F);
            float var6 = (float)var2 + ((float)var4 - 16.0F * var5) * 0.5F;
            float var7 = (float)var3 + ((float)var4 - 16.0F * var5) * 0.5F;
            PoseStack var8 = var0.pose();
            var8.pushPose();

            try {
                var8.translate(var6, var7, 0.0F);
                var8.scale(var5, var5, 1.0F);
                var0.renderFakeItem(var1, 0, 0);
            } finally {
                var8.popPose();
            }

        }
    }

    private static String shortSlotTag(CrowdLoadouts.Slot var0) {
        String var10000;
        switch (var0) {
            case HEAD:
                var10000 = Texts.tr("unit_equip.tag_head");
                break;
            case CHEST:
                var10000 = Texts.tr("unit_equip.tag_chest");
                break;
            case LEGS:
                var10000 = Texts.tr("unit_equip.tag_legs");
                break;
            case FEET:
                var10000 = Texts.tr("unit_equip.tag_feet");
                break;
            case MAINHAND:
                var10000 = Texts.tr("unit_equip.tag_main");
                break;
            case OFFHAND:
                var10000 = Texts.tr("unit_equip.tag_off");
                break;
            default:
                throw new IllegalStateException();
        }

        return var10000;
    }

    protected void drawTooltips(GuiGraphics var1, int var2, int var3) {
        CrowdLoadouts.Profile var4 = this.currentProfile();

        for(int var5 = 0; var5 < SLOT_ORDER.length; ++var5) {
            CrowdLoadouts.Slot var6 = SLOT_ORDER[var5];
            int var7 = this.px(this.slotColX);
            int var8 = this.py(this.slotStartY + var5 * this.slotStride);
            if (var2 >= var7 && var2 < var7 + this.slotCell && var3 >= var8 && var3 < var8 + this.slotCell) {
                CrowdLoadouts.Choice var9 = CrowdLoadouts.singleChoice(var4, var6);
                ItemStack var10 = var9 == null ? ItemStack.EMPTY : CrowdEquipmentRender.item(var9);
                String var11 = Texts.tr("equipment." + var6.name().toLowerCase(Locale.ROOT));
                if (var10 != null && !var10.isEmpty()) {
                    UiKit.tooltip(var1, var11 + " · " + var10.getHoverName().getString() + "\n" + Texts.tr("unit_equip.slot_clear_hint"), var2, var3);
                } else {
                    UiKit.tooltip(var1, var11 + " · " + Texts.tr("unit_equip.slot_empty_hint"), var2, var3);
                }

                return;
            }
        }

        int var12 = this.inventorySlotAt((double)var2, (double)var3);
        if (var12 >= 0) {
            ItemStack var13 = this.inventoryStack(var12);
            if (!var13.isEmpty()) {
                var1.renderTooltip(this.font, var13, var2, var3);
                return;
            }
        }

        super.drawTooltips(var1, var2, var3);
    }

    protected int nominalHeight() {
        return Loadout.replace$nominalHeight(this);
    }

    protected void buildWidgets() {
        Loadout.replace$buildWidgets(this);
    }

    void clearAllSlots() {
        Loadout.replace$clearAllSlots(this);
    }

    public boolean mouseClicked(double var1, double var3, int var5) {
        return Loadout.replace$mouseClicked(this, var1, var3, var5);
    }

    protected void drawContent(GuiGraphics var1, int var2, int var3, float var4) {
        Loadout.replace$drawContent(this, var1, var2, var3, var4);
    }

    private void drawInvCell(GuiGraphics var1, int var2, int var3, int var4, int var5, int var6, int var7) {
        Loadout.replace$drawInvCell(this, var1, var2, var3, var4, var5, var6, var7);
    }
}
