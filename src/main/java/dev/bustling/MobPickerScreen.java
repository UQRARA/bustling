package dev.bustling;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;

public final class MobPickerScreen extends Screen {
   private static final int PER_PAGE = 12;
   private static final int COLS = 3;
   private static final int W = 340;
   private static final int H = 210;
   private final List<Button> entryButtons = new ArrayList<>();
   private int page = 0;
   private int left;
   private int top;

   public MobPickerScreen() {
      super(Component.literal("熙熙攘攘 · 添加散步对象"));
   }

   public boolean isPauseScreen() {
      return false;
   }

   private List<EntityType<?>> types() {
      return MobLibrary.all();
   }

   private int pages() {
      return Math.max(1, (this.types().size() + 12 - 1) / 12);
   }

   protected void init() {
      int var1 = Math.min(340, this.width - 12);
      int var2 = Math.min(210, this.height - 12);
      this.left = (this.width - var1) / 2;
      this.top = (this.height - var2) / 2;
      byte var3 = 8;
      int var4 = var1 - var3 * 2;
      int var5 = (var4 - 8) / 3;
      List var6 = this.types();
      int var7 = this.page * 12;

      for (int var8 = 0; var8 < 12; var8++) {
         int var9 = var7 + var8;
         if (var9 >= var6.size()) {
            break;
         }

         EntityType var10 = (EntityType)var6.get(var9);
         String var11 = MobLibrary.idOf(var10);
         int var12 = var8 % 3;
         int var13 = var8 / 3;
         Button var14 = Button.builder(var10.getDescription(), var2x -> {
            CrowdData.Emitter var3x = EditTool.selected();
            if (var3x != null) {
               EditTool.addMob(var3x, var11);
            }

            this.page = Math.min(this.page, this.pages() - 1);
            this.rebuild();
         }).bounds(this.left + var3 + var12 * (var5 + 4), this.top + 30 + var13 * 20, var5, 18).build();
         this.entryButtons.add(var14);
         this.addRenderableWidget(var14);
      }

      this.addRenderableWidget(Button.builder(Component.literal("◀"), var1x -> {
         if (this.page > 0) {
            this.page--;
            this.rebuild();
         }
      }).bounds(this.left + var3, this.top + var2 - 24, 30, 18).build());
      this.addRenderableWidget(Button.builder(Component.literal("▶"), var1x -> {
         if (this.page < this.pages() - 1) {
            this.page++;
            this.rebuild();
         }
      }).bounds(this.left + var3 + 34, this.top + var2 - 24, 30, 18).build());
      this.addRenderableWidget(
         Button.builder(Component.literal("返回"), var1x -> this.onClose()).bounds(this.left + var3 + var4 - 60, this.top + var2 - 24, 60, 18).build()
      );
   }

   private void rebuild() {
      this.clearWidgets();
      this.entryButtons.clear();
      this.init();
   }

   public void render(GuiGraphics var1, int var2, int var3, float var4) {
      this.renderBackground(var1);
      int var5 = Math.min(340, this.width - 12);
      int var6 = Math.min(210, this.height - 12);
      var1.fill(this.left, this.top, this.left + var5, this.top + var6, -534765536);
      var1.fill(this.left, this.top, this.left + var5, this.top + 16, -6661195);
      var1.fill(this.left, this.top + 16, this.left + var5, this.top + 17, -3100448);

      for (Renderable var8 : this.renderables) {
         var8.render(var1, var2, var3, var4);
      }

      var1.drawCenteredString(this.font, this.title, this.left + var5 / 2, this.top + 4, 16777215);
      String var9 = "第 " + (this.page + 1) + " / " + this.pages() + " 页    共 " + this.types().size() + " 种实体";
      var1.drawString(this.font, var9, this.left + 8, this.top + var6 - 22, -6297345, false);
      CrowdData.Emitter var10 = EditTool.selected();
      if (var10 != null) {
         var1.drawString(this.font, "加入: " + var10.id, this.left + 8, this.top + 20, -4214560, false);
      }
   }
}
