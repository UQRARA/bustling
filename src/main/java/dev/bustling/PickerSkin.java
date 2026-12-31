package dev.bustling;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.network.chat.Component;

final class PickerSkin {
   private PickerSkin() {
   }

   static void layout(MobPickerScreen var0, int var1, int var2, int var3, int var4) {
      int var5 = Math.min(210, var0.height - 12);
      int var6 = Math.min(340, var0.width - 12);
      int var7 = 0;
      int var8 = var0.children().size() - 3;
      int var9 = Math.min(29, Math.max(16, (var5 - 74) / 4));

      for (GuiEventListener var11 : var0.children()) {
         if (var11 instanceof AbstractWidget var12) {
            if (var7 < var8) {
               var12.setY(var2 + 45 + var9 * (var7 / 3));
               var12.setHeight(var9 - 4);
            } else if (var7 == var8) {
               var12.active = var3 > 0;
            } else if (var7 == var8 + 1) {
               var12.active = var3 < var4 - 1;
            } else {
               var12.setMessage(Component.literal(Texts.tr("common.back")));
            }

            var7++;
         }
      }
   }

   static void paint(MobPickerScreen var0, GuiGraphics var1, int var2, int var3, float var4, int var5, int var6, int var7, int var8, int var9) {
      var0.renderBackground(var1);
      UiStyle.load();
      UiTheme.reloadIfChanged();
      UiStyle.begin();

      try {
         int var10 = Math.min(210, var0.height - 12);
         int var11 = Math.min(340, var0.width - 12);
         PanelSkin.panel(var1, var5, var6, var11, var10);
         PanelSkin.banner(var1, var5 + 3, var6 + 3, var11 - 6, UiTheme.area);
         String var12 = Texts.tr("picker.add");
         int var13 = var5 + (var11 - 16 - PanelSkin.font().width(var12)) / 2;
         if (!PanelSkin.small && !PanelSkin.hc) {
            PanelSkin.bands(var1, var5 + 3, var6 + 3, var13, var13 + 16 + PanelSkin.font().width(var12), var5 + var11 - 4);
         }

         PanelSkin.glyph(var1, 3, var13, var6 + 6, 12, 3);
         PanelSkin.lettering(var1, var12, var13 + 16, var6 + 8, 16774360, true);
         CrowdData.Emitter var14 = EditTool.selected();
         String var15 = var14 == null ? Texts.tr("picker.none") : Texts.tr("picker.current", var14.id);
         PanelSkin.text(var1, UiKit.ellipsis(PanelSkin.font(), var15, var11 - 16), var5 + 8, var6 + 28, UiTheme.muted);
         PanelSkin.sectionCard(var1, UiRect.of(var5 + 5, var6 + 40, var11 - 10, var10 - 77), -1);
         int var16 = 0;
         int var17 = var0.children().size() - 3;

         for (GuiEventListener var19 : var0.children()) {
            if (var19 instanceof Button var20) {
               int var21 = var16++ - var17;
               boolean var22 = var20.isFocused() || var20.isMouseOver(var2, var3);
               boolean var23 = var21 == 0 || var21 == 1;
               int var24 = var21 == 0 ? 22 : (var21 == 1 ? 23 : (var21 == 2 ? 22 : -1));
               if (var23) {
                  PanelSkin.frame(var1, var20.getX(), var20.getY(), var20.getWidth(), var20.getHeight(), !var20.active ? 7 : (var22 ? 5 : 4));
                  PanelSkin.glyph(
                     var1, var24, var20.getX() + (var20.getWidth() - 12) / 2, var20.getY() + (var20.getHeight() - 12) / 2, 12, var20.active ? 0 : 1
                  );
               } else {
                  String var25 = var20.getMessage().getString();
                  PanelSkin.button(
                     var1,
                     var20.getX(),
                     var20.getY(),
                     var20.getWidth(),
                     var20.getHeight(),
                     !var20.active ? UiKit.BtnState.DISABLED : (var22 ? UiKit.BtnState.HOVER : UiKit.BtnState.NORMAL),
                     UiTheme.area,
                     var24,
                     var25,
                     false,
                     0
                  );
               }
            }
         }

         PanelSkin.rule(var1, var5 + 8, var6 + var10 - 31, var11 - 16);
         String var29 = Texts.tr("picker.total", var7 + 1, var8, var9);
         if (PanelSkin.font().width(var29) > var11 - 154) {
            var29 = Texts.tr("picker.page", var7 + 1, var8);
         }

         PanelSkin.textCenter(var1, var29, var5 + var11 / 2, var6 + var10 - 19, UiTheme.text);
      } finally {
         UiStyle.end();
      }
   }
}
