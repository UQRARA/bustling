package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Objects;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.Entity;

final class PackPreview {
   private static final String PROXY = "ysm-pack-picker";
   private static final int GAP = 10;
   private static final int HOVER_DELAY = 140;
   private ClientSkinPacks.Listing hovered;
   private long entered;
   private boolean failed;

   boolean draw(GuiGraphics var1, int var2, int var3, ClientSkinPacks.Listing var4) {
      long var5 = Util.getMillis();
      if (!Objects.equals(this.hovered, var4)) {
         this.clear();
         this.hovered = var4;
         this.entered = var5;
      }

      if (var4 != null && var5 - this.entered >= 140L) {
         UiRect var7 = UiRect.of(4, 4, Math.max(0, var1.guiWidth() - 8), Math.max(0, var1.guiHeight() - 8));
         int var8 = Math.min(104, var7.w());
         int var9 = Math.min(111, var7.h());
         if (var8 >= 48 && var9 >= 54) {
            UiRect var10 = UiRect.placeNearCursor(var2, var3, var8, var9, 10, var7);
            var1.flush();
            PoseStack var11 = var1.pose();
            var11.pushPose();

            try {
               var11.translate(0.0F, 0.0F, 400.0F);
               this.drawTooltip(var1, var4, var10, var5);
            } finally {
               var11.popPose();
            }

            return true;
         } else {
            return false;
         }
      } else {
         return false;
      }
   }

   // $VF: Could not inline inconsistent finally blocks
   // Please report this to the Vineflower issue tracker, at https://github.com/Vineflower/vineflower/issues with a copy of the class file (if you have the rights to distribute it!)
   private void drawTooltip(GuiGraphics var1, ClientSkinPacks.Listing var2, UiRect var3, long var4) {
      int var6 = var3.x();
      int var7 = var3.y();
      int var8 = var3.w();
      int var9 = var3.h();
      int var10 = var3.centerX();
      Font var11 = Minecraft.getInstance().font;
      var1.fill(var6, var7, var6 + var8, var7 + var9, UiStyle.orbit() ? 0xFF000000 | UiTheme.panel : -15129810);
      var1.renderOutline(var6, var7, var8, var9, -10454646);
      var1.fill(var6 + 1, var7 + 1, var6 + var8 - 1, var7 + 16, UiStyle.orbit() ? -5847862 : -14009527);
      UiKit.fillA(var1, var6 + 1, var7 + 16, var8 - 2, 1, UiTheme.copper, 130);
      UiKit.textCenter(var1, UiKit.ellipsis(var11, var2.name(), var8 - 8), var10, var7 + 5, UiTheme.text);
      boolean var12 = !var2.description().isBlank() && var9 >= 72;
      int var13 = var7 + var9 - (var12 ? 15 : 2);
      float var14 = Math.min(29.0F, (var13 - var7 - 17) * 0.34F);
      float var15 = 24.0F + (float)((var4 - this.entered - 140L) % 6800L) * 0.052941177F;
      var1.flush();
      boolean var16 = false;

      try (UiScissor.Scope var19 = UiScissor.push(var1, var6 + 1, var7 + 17, Math.max(0, var8 - 2), Math.max(0, var13 - (var7 + 17)))) {
         if (!this.failed) {
            var16 = drawModel(var1, var2, var10, var13 - 10, var14, var15, var4);
         }
      } catch (LinkageError | RuntimeException var28) {
         this.failed = true;
         Bustling.LOGGER.warn("Could not preview skin pack {}", var2.rowId(), var28);
      }

      if (!var16) {
         UiKit.textCenter(var1, Texts.tr("edit.no_preview"), var10, (var7 + 17 + var13) / 2, UiTheme.dim);
      }

      if (var12) {
         UiKit.textCenter(var1, UiKit.ellipsis(var11, var2.description(), var8 - 8), var10, var7 + var9 - 12, UiTheme.muted);
      }
   }

   private static boolean drawModel(GuiGraphics var0, ClientSkinPacks.Listing var1, int var2, int var3, float var4, float var5, long var6) {
      if (var1.source() == ClientSkinPacks.Source.YSM) {
         Entity var8 = YsmClientModels.instance("ysm-pack-picker", 0, var1.rowId(), "");
         if (var8 == null) {
            return false;
         }

         ModelPreview.entity(var0, var8, var2, var3, var4, var5, var6);
      } else {
         SkinLibrary.Skin var9 = ClientSkinPacks.previewSkin(var1.rowId());
         if (var9 == null) {
            return false;
         }

         ModelPreview.skin(var0, var9, var2, var3, var4, var5);
      }

      return true;
   }

   void clear() {
      if (this.hovered != null && this.hovered.source() == ClientSkinPacks.Source.YSM) {
         YsmClientModels.releasePreview("ysm-pack-picker");
      }

      this.hovered = null;
      this.failed = false;
   }
}
