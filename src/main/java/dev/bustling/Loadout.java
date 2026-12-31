package dev.bustling;

import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;

final class Loadout {
    static Loadout.State st(UnitEquipmentScreen var0) {
        return (Loadout.State)var0.panelData;
    }

    static int replace$nominalHeight(UnitEquipmentScreen var0) {
        return 252;
    }

    static void replace$buildWidgets(UnitEquipmentScreen sc) {
        Loadout.State state = new Loadout.State();
        sc.panelData = state;
        sc.leftX = UiMetrics.PAD;
        sc.leftY = UiMetrics.HEADER_H + UiMetrics.PAD;
        sc.leftW = Compat1201.clamp(sc.panelW * 41 / 100, 136, 166);
        sc.leftH = sc.panelH - sc.leftY - UiMetrics.PAD;
        sc.slotCell = Compat1201.clamp((sc.leftH - 22) / 6 - 3, 15, 22);
        sc.slotStride = sc.slotCell + 3;
        sc.slotColX = sc.leftX + sc.leftW - sc.slotCell - UiMetrics.PAD_COMPACT;
        sc.slotStartY = sc.leftY + Math.max(UiMetrics.PAD_COMPACT, (sc.leftH - UnitEquipmentScreen.SLOT_ORDER.length * sc.slotStride) / 2);
        sc.previewX = sc.leftX + UiMetrics.PAD_COMPACT;
        sc.previewY = sc.leftY + UiMetrics.PAD_COMPACT;
        sc.previewW = Math.max(48, sc.slotColX - sc.previewX - UiMetrics.GAP);
        sc.previewH = sc.leftH - UiMetrics.PAD_COMPACT * 2;
        sc.sideX = sc.leftX + sc.leftW + UiMetrics.GAP;
        sc.sideY = sc.leftY;
        sc.sideW = sc.panelW - sc.sideX - UiMetrics.PAD;
        sc.sideH = sc.leftH;
        int colW = (sc.sideW - UiMetrics.PAD_COMPACT * 2) / 9;
        int colH = (sc.sideH - 72) / 5;
        sc.inventoryStride = Compat1201.clamp(Math.min(colW, colH), 10, 18);
        // E1: Keep only ONE clean Clear All button (right-click slot or Delete clears current slot; top-left Back/ESC finishes)
        int btnW = Math.min(sc.sideW - UiMetrics.PAD_COMPACT * 2, 110);
        int btnX = sc.px(sc.sideX + (sc.sideW - btnW) / 2);
        int btnY = sc.py(sc.sideY + sc.sideH - UiMetrics.ROW_H_COMPACT - UiMetrics.PAD_COMPACT);
        state.clear = null;
        state.done = null;
        state.reset = Desk.add(sc, Texts.tr("unit_equip.clear_all"), UiIcons.MODE_DELETE, UiButton.Style.BUTTON, sc::clearAllSlots)
                .accent(Desk.error());
        Desk.set(state.reset, btnX, btnY, btnW, UiMetrics.ROW_H_COMPACT, true);
    }

    static void replace$clearAllSlots(UnitEquipmentScreen var0) {
        if (var0.currentProfile() != null) {
            Loadout.State var1 = st(var0);
            if (var1.armed()) {
                var0.orig$clearAllSlots();
                var1.expiry = 0L;
            } else {
                var1.expiry = System.currentTimeMillis() + 3000L;
                ToolSounds.step(true);
            }

        }
    }

    static boolean replace$mouseClicked(UnitEquipmentScreen var0, double var1, double var3, int var5) {
        Loadout.State var6 = st(var0);
        if (var6.reset == null || !var6.reset.isMouseOver(var1, var3)) {
            var6.expiry = 0L;
        }

        return var0.orig$mouseClicked(var1, var3, var5);
    }

    static String slotName(CrowdLoadouts.Slot var0) {
        return Texts.tr("equipment." + var0.name().toLowerCase(Locale.ROOT));
    }

    static void replace$drawContent(UnitEquipmentScreen var0, GuiGraphics var1, int var2, int var3, float var4) {
        CrowdLoadouts.Profile var5 = var0.currentProfile();
        Loadout.State var6 = st(var0);
        int var7 = var0.px(var0.leftX);
        int var8 = var0.py(var0.leftY);
        int var9 = var0.px(var0.previewX);
        int var10 = var0.py(var0.previewY);
        int var11 = var0.previewW;
        int var12 = var0.previewH;
        Desk.card(var1, var7, var8, var0.leftW, var0.leftH);
        long var13 = System.currentTimeMillis();
        boolean var15 = var6.nextTry <= var13;
        boolean var16 = FieldPreview.show(var1, var0.previewMob, var0.previewSeed, "unit-equip-ysm", 0, var5, var9, var10, var11, var12 - 21, var2, var3, var13, var15, 1.0F);
        if (!var16 && var15) {
            var6.nextTry = var13 + 1200L;
        }

        String var17 = slotName(var0.selected);
        int var18 = 0;

        for(int var19 = 0; var19 < UnitEquipmentScreen.SLOT_ORDER.length; ++var19) {
            CrowdLoadouts.Slot var20 = UnitEquipmentScreen.SLOT_ORDER[var19];
            int var21 = var0.px(var0.slotColX);
            int var22 = var0.py(var0.slotStartY + var19 * var0.slotStride);
            int var23 = var0.slotCell;
            boolean var24 = var20 == var0.selected;
            boolean var25 = Desk.hit((double)var2, (double)var3, var21, var22, var23, var23);
            PanelSkin.fill(var1, var21, var22, var23, var23, var24 ? UiTheme.mix(Desk.well(), Desk.brass(), 0.23D) : Desk.well());
            PanelSkin.edge(var1, var21, var22, var23, var23, var24 ? Desk.brass() : (var25 ? Desk.sea() : Desk.rim()));
            if (var24) {
                PanelSkin.fill(var1, var21 - 3, var22 + 3, 2, var23 - 6, Desk.brass());
                PanelSkin.fill(var1, var21 - 5, var22 + var23 / 2 - 1, 2, 2, Desk.brass());
            }

            CrowdLoadouts.Choice var26 = CrowdLoadouts.singleChoice(var5, var20);
            ItemStack var27 = var26 == null ? ItemStack.EMPTY : CrowdEquipmentRender.item(var26);
            if (var27 != null && !var27.isEmpty()) {
                ++var18;
                UnitEquipmentScreen.drawScaledItem(var1, var27, var21 + 2, var22 + 2, var23 - 4);
            } else {
                Desk.outlineSlot(var1, var20, var21 + 2, var22 + 2, var23 - 4);
            }
        }

        int var33 = var10 + var12 - 21;
        PanelSkin.fill(var1, var9 + 1, var33, var11 - 2, 20, Desk.bed());
        PanelSkin.glyph(var1, 45, var9 + 4, var33 + 4, 12, 0);
        String var34 = var18 + "/6";
        PanelSkin.text(var1, Desk.cut(Desk.tr("equipment"), var11 - 24 - Desk.fw(var34)), var9 + 19, var33 + 6, Desk.ink());
        PanelSkin.textRight(var1, var34, var9 + var11 - 5, var33 + 6, Desk.sea());
        int var35 = var0.px(var0.sideX);
        int var36 = var0.py(var0.sideY);
        int var37 = var0.sideW;
        Desk.card(var1, var35, var36, var37, var0.sideH);
        String var38 = Desk.tr("equip_slot");
        int var39 = Desk.fw(var17) + 12;
        Desk.lineTitle(var1, var35 + 6, var36 + 7, var37 - var39 - 15, 45, var38, Desk.brass());
        int var40 = var35 + var37 - var39 - 5;
        PanelSkin.fill(var1, var40, var36 + 4, var39, 14, UiTheme.mix(Desk.well(), Desk.sea(), 0.15D));
        PanelSkin.textCenter(var1, var17, var40 + var39 / 2, var36 + 7, Desk.sea());
        var0.drawInventoryGrid(var1, var2, var3);
        CrowdLoadouts.Choice var41 = CrowdLoadouts.singleChoice(var5, var0.selected);
        ItemStack var28 = var41 == null ? ItemStack.EMPTY : CrowdEquipmentRender.item(var41);
        int var29 = var0.py(var0.wornY()) + var0.inventoryStride + 3;
        int var30 = var36 + var0.sideH - 24 - var29;
        if (var30 >= 13) {
            if (var30 >= 19) {
                PanelSkin.fill(var1, var35 + 7, var29, var37 - 14, 1, Desk.rim());
            }

            int var31 = var29 + (var30 - 8) / 2;
            String var32 = var6.armed() ? Desk.tr("clear_warn") : (var28 != null && !var28.isEmpty() ? var28.getHoverName().getString() : Desk.tr("slot_guide"));
            PanelSkin.textCenter(var1, Desk.cut(var32, var37 - 12), var35 + var37 / 2, var31, var6.armed() ? Desk.error() : Desk.soft());
        }

        if (var6.reset != null) {
            var6.reset.setLabel(var6.armed() ? Desk.tr("clear_now") : Texts.tr("unit_equip.clear_all"));
            var6.reset.setSelected(var6.armed());
            var6.reset.active = var5 != null;
        }

        if (var6.clear != null) {
            var6.clear.active = var41 != null;
        }

    }

    static void replace$drawInvCell(UnitEquipmentScreen var0, GuiGraphics var1, int var2, int var3, int var4, int var5, int var6, int var7) {
        ItemStack var8 = var0.inventoryStack(var5);
        boolean var9 = var0.canEquip(var8);
        boolean var10 = Desk.hit((double)var6, (double)var7, var2, var3, var4, var4);
        PanelSkin.fill(var1, var2, var3, var4, var4, var9 ? UiTheme.mix(Desk.well(), Desk.sea(), var10 ? 0.21D : 0.09D) : Desk.well());
        int var11 = var10 ? (var9 ? Desk.brass() : Desk.soft()) : (var9 ? Desk.sea() : (PanelSkin.day ? 11781067 : 4280924));
        PanelSkin.edge(var1, var2, var3, var4, var4, var11);
        if (!var8.isEmpty()) {
            UnitEquipmentScreen.drawScaledItem(var1, var8, var2 + 1, var3 + 1, var4 - 2);
            if (!var9) {
                var1.pose().pushPose();
                var1.pose().translate(0.0F, 0.0F, 199.0F);
                var1.fill(var2 + 1, var3 + 1, var2 + var4 - 1, var3 + var4 - 1, PanelSkin.day ? 1893590503 : 1947540773);
                var1.pose().popPose();
            }

        }
    }

    static final class State {
        UiButton clear;
        UiButton reset;
        UiButton done;
        long expiry;
        long nextTry;

        boolean armed() {
            return this.expiry > System.currentTimeMillis();
        }
    }
}
