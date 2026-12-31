package dev.bustling;

import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

final class CrowdSeatScreen extends UiScreen {
   private static final int COLUMNS = 9;
   private static final int SEAT_COLUMNS = 4;
   private static final int PAGE_SIZE = 12;
   private static final int VALUE_W = 64;
   private static final int SUFFIX_W = 10;
   private final Screen parent;
   private UiRect seatCard = UiRect.EMPTY;
   private UiRect invCard = UiRect.EMPTY;
   private UiRect tipRect = UiRect.EMPTY;
   private UiRect footerCard = UiRect.EMPTY;
   private int stride;
   private int seatGridX;
   private int invGridX;
   private int gridTopY;
   private int hotbarY;
   private int page;
   private List<String> configured = List.of();
   private UiButton previous;
   private UiButton next;

   CrowdSeatScreen(Screen var1) {
      super(Texts.tr("seat.title"));
      this.parent = var1;
   }

   @Override
   protected Screen parentScreen() {
      return this.parent;
   }

   @Override
   protected boolean hasSettingsShortcut() {
      return false;
   }

   @Override
   protected boolean showReset() {
      return false;
   }

   @Override
   protected int nominalWidth() {
      return 292;
   }

   @Override
   protected int nominalHeight() {
      return 182;
   }

   @Override
   protected int titleIcon() {
      return 44;
   }

   @Override
   protected int accentColor() {
      return 8828630;
   }

   @Override
   protected void buildWidgets() {
      UiRect var1 = this.bodyRect;
      this.footerCard = var1.bottomSlice(22);
      var1 = var1.trimBottom(22, 3);
      this.tipRect = var1.bottomSlice(10);
      var1 = var1.trimBottom(10, 4);
      byte var2 = 6;
      byte var3 = 15;
      byte var4 = 6;
      int var5 = (var1.w() - 6 - 4 * var2) / 13;
      int var6 = (var1.h() - var3 - var4 - 5) / 4;
      this.stride = Compat1201.clamp((long)Math.min(var5, var6), 9, 18);
      int var7 = 4 * this.stride + 2 * var2;
      int var8 = 9 * this.stride + 2 * var2;
      int var9 = var7 + 6 + var8;
      UiRect var10 = var1.center(Math.min(var1.w(), var9), var1.h());
      this.seatCard = var10.leftSlice(Math.min(var10.w(), var7));
      this.invCard = var10.rightSlice(Math.min(var10.w(), var8));
      this.seatGridX = this.seatCard.x() + (this.seatCard.w() - 4 * this.stride) / 2;
      this.invGridX = this.invCard.x() + (this.invCard.w() - 9 * this.stride) / 2;
      this.gridTopY = this.seatCard.y() + var3;
      this.hotbarY = this.gridTopY + 3 * this.stride + 5;
      this.configured = this.seatIds();
      this.page = Math.min(this.page, this.lastPage());
      int var11 = Math.min(16, Math.max(12, this.stride - 1));
      this.previous = (UiButton)this.addRenderableWidget(
         new UiButton(this.seatGridX, this.hotbarY, 16, var11, "", 22, UiButton.Style.BUTTON, () -> this.changePage(-1)).accent(this.accent)
      );
      this.next = (UiButton)this.addRenderableWidget(
         new UiButton(this.seatGridX + 4 * this.stride - 16, this.hotbarY, 16, var11, "", 23, UiButton.Style.BUTTON, () -> this.changePage(1))
            .accent(this.accent)
      );
      UiRect var12 = this.footerCard.inset(6, 3);
      int var13 = Math.min(16, Math.max(12, var12.h()));
      int var14 = var12.y() + (var12.h() - var13) / 2;
      this.addRenderableWidget(
         new UiValue(
            var12.right() - 10 - 64,
            var14,
            64,
            var13,
            0.0,
            100.0,
            5.0,
            () -> ClientBehavior.remote == null ? CrowdSeat.chance() : ClientBehavior.remote.chance,
            var0 -> {
               if (!ClientBehavior.locked()) {
                  if (ClientBehavior.remote == null) {
                     CrowdSeat.setChance((int)var0);
                  } else {
                     ClientBehavior.remote.chance = (int)var0;
                  }

                  ClientBehavior.save();
               }
            },
            0,
            true
         )
      );
   }

   private List<String> seatIds() {
      return ClientBehavior.remote == null ? CrowdSeat.configuredBlocks() : List.copyOf(ClientBehavior.remote.seats.keySet());
   }

   private boolean addSeat(BlockItem var1) {
      Block var2 = var1.getBlock();
      if (ClientBehavior.remote == null) {
         return CrowdSeat.add(var2);
      } else {
         Map var3 = ClientBehavior.remote.seats;
         String var4 = BuiltInRegistries.BLOCK.getKey(var2).toString();
         return var3.size() < 64 && var4.length() <= 160 && var3.putIfAbsent(var4, CrowdSeat.defaultHeight(var2)) == null;
      }
   }

   private int lastPage() {
      return Math.max(0, (this.configured.size() - 1) / 12);
   }

   private void changePage(int var1) {
      this.page = Compat1201.clamp((long)(this.page + var1), 0, this.lastPage());
   }

   private int cellAt(double var1, double var3, int var5, int var6, int var7, int var8) {
      int var9 = (int)Math.floor(var1 - var5);
      int var10 = (int)Math.floor(var3 - var6);
      return var9 >= 0
            && var10 >= 0
            && var9 < var7 * this.stride
            && var10 < var8 * this.stride
            && var9 % this.stride != this.stride - 1
            && var10 % this.stride != this.stride - 1
         ? var10 / this.stride * var7 + var9 / this.stride
         : -1;
   }

   private int inventoryAt(double var1, double var3) {
      int var5 = this.cellAt(var1, var3, this.invGridX, this.gridTopY, 9, 3);
      return var5 >= 0 ? var5 + 9 : this.cellAt(var1, var3, this.invGridX, this.hotbarY, 9, 1);
   }

   private ItemStack inventoryStack(int var1) {
      return this.minecraft.player != null && var1 >= 0 ? this.minecraft.player.getInventory().getItem(var1) : ItemStack.EMPTY;
   }

   private ItemStack seatStack(String var1) {
      return ((Block)BuiltInRegistries.BLOCK.get(Compat1201.parseRl(var1))).asItem().getDefaultInstance();
   }

   @Override
   public boolean mouseClicked(double var1, double var3, int var5) {
      if (super.mouseClicked(var1, var3, var5)) {
         return true;
      } else if (ClientBehavior.locked()) {
         return false;
      } else if (var5 == 0) {
         int var9 = this.inventoryAt(var1, var3);
         if (var9 < 0) {
            return false;
         } else {
            Item var11;
            if ((var11 = this.inventoryStack(var9).getItem()) instanceof BlockItem) {
               BlockItem var10 = (BlockItem)var11;
               if (this.addSeat(var10)) {
                  this.configured = this.seatIds();
                  this.page = this.lastPage();
                  ClientBehavior.save();
               }
            }

            return true;
         }
      } else if (var5 == 1) {
         int var6 = this.cellAt(var1, var3, this.seatGridX, this.gridTopY, 4, 3);
         int var7 = this.page * 12 + var6;
         if (var6 >= 0 && var7 < this.configured.size()) {
            String var8 = this.configured.get(var7);
            if (hasShiftDown()) {
               if (ClientBehavior.remote == null) {
                  CrowdSeat.remove(var8);
               } else {
                  ClientBehavior.remote.seats.remove(var8);
               }

               this.configured = this.seatIds();
               this.page = Math.min(this.page, this.lastPage());
            } else if (ClientBehavior.remote == null) {
               CrowdSeat.toggleHeight(var8);
            } else {
               ClientBehavior.remote
                  .seats
                  .computeIfPresent(var8, (var0, var1x) -> var1x == CrowdSeat.Height.HALF ? CrowdSeat.Height.FULL : CrowdSeat.Height.HALF);
            }

            ClientBehavior.save();
            return true;
         } else {
            return false;
         }
      } else {
         return false;
      }
   }

   @Override
   protected void drawContent(GuiGraphics var1, int var2, int var3, float var4) {
      if (ClientBehavior.remote != null) {
         this.configured = this.seatIds();
         this.page = Math.min(this.page, this.lastPage());
      }

      UiKit.sectionCard(var1, this.seatCard, this.accent);
      UiKit.sectionCard(var1, this.invCard, -1);
      UiKit.sectionCard(var1, this.footerCard, -1);
      UiKit.text(var1, UiKit.ellipsis(this.font, Texts.tr("seat.blocks"), this.seatCard.w() - 12), this.seatGridX, this.seatCard.y() + 4, UiTheme.text);
      UiKit.text(var1, UiKit.ellipsis(this.font, Texts.tr("seat.inventory"), this.invCard.w() - 12), this.invGridX, this.invCard.y() + 4, UiTheme.text);
      int var5 = this.cellAt(var2, var3, this.seatGridX, this.gridTopY, 4, 3);

      for (int var6 = 0; var6 < 12; var6++) {
         int var7 = this.page * 12 + var6;
         String var8 = var7 < this.configured.size() ? this.configured.get(var7) : null;
         this.drawSlot(
            var1,
            this.seatGridX + var6 % 4 * this.stride,
            this.gridTopY + var6 / 4 * this.stride,
            var8 == null ? ItemStack.EMPTY : this.seatStack(var8),
            var6 == var5 && var8 != null,
            true,
            var8 != null
         );
      }

      int var11 = this.inventoryAt(var2, var3);

      for (int var12 = 0; var12 < 36; var12++) {
         ItemStack var14 = this.inventoryStack(var12);
         int var9 = var12 < 9 ? this.hotbarY : this.gridTopY + (var12 / 9 - 1) * this.stride;
         boolean var10 = var14.getItem() instanceof BlockItem;
         this.drawSlot(var1, this.invGridX + var12 % 9 * this.stride, var9, var14, var10 && var11 == var12, var10, false);
      }

      this.previous.active = this.page > 0;
      this.next.active = this.page < this.lastPage();
      UiKit.textCenter(
         var1,
         this.page + 1 + "/" + (this.lastPage() + 1),
         this.seatGridX + 4 * this.stride / 2,
         this.hotbarY + Math.max(0, (this.previous.getHeight() - 8) / 2),
         UiTheme.muted
      );
      UiKit.text(var1, UiKit.ellipsis(this.font, Texts.tr("seat.pick_tip"), this.tipRect.w()), this.tipRect.x(), this.tipRect.y() + 1, UiTheme.muted);
      UiRect var13 = this.footerCard.inset(6, 3);
      UiKit.labeledRow(var1, this.font, var13, 76, 4, -1, Texts.tr("seat.chance"), this.accent, UiTheme.text);
      UiKit.textRight(var1, "%", var13.right(), var13.y() + (var13.h() - 8) / 2, UiTheme.muted);
   }

   private void drawSlot(GuiGraphics var1, int var2, int var3, ItemStack var4, boolean var5, boolean var6, boolean var7) {
      int var8 = this.stride - 1;
      UiKit.field(var1, var2, var3, var8, var8, UiTheme.field);
      if (!var4.isEmpty()) {
         int var9 = Math.min(16, var8 - 2);
         var1.pose().pushPose();
         var1.pose().translate(var2 + (var8 - var9) / 2.0F, var3 + (var8 - var9) / 2.0F, 0.0F);
         var1.pose().scale(var9 / 16.0F, var9 / 16.0F, 1.0F);
         var1.renderItem(var4, 0, 0);
         var1.pose().popPose();
         if (!var6) {
            var1.fill(var2 + 1, var3 + 1, var2 + var8 - 1, var3 + var8 - 1, 200, UiTheme.alpha(UiTheme.shade, 155));
         }
      } else if (var7) {
         UiKit.textCenter(var1, "?", var2 + var8 / 2, var3 + (var8 - 8) / 2, UiTheme.muted);
      }

      if (var5) {
         var1.renderOutline(var2, var3, var8, var8, UiTheme.alpha(this.accent, 235));
      }
   }

   @Override
   protected void drawOverlay(GuiGraphics var1, int var2, int var3) {
      int var4 = this.cellAt(var2, var3, this.seatGridX, this.gridTopY, 4, 3);
      int var5 = this.page * 12 + var4;
      if (var4 >= 0 && var5 < this.configured.size()) {
         String var8 = this.configured.get(var5);
         ItemStack var7 = this.seatStack(var8);
         if (var7.isEmpty()) {
            var1.renderTooltip(this.font, Component.literal(var8), var2, var3);
         } else {
            var1.renderComponentTooltip(
               this.font,
               List.of(
                  var7.getHoverName(),
                  Component.literal(
                        Texts.tr(
                           (ClientBehavior.remote == null ? CrowdSeat.height(var8) : (CrowdSeat.Height)ClientBehavior.remote.seats.get(var8))
                                 == CrowdSeat.Height.HALF
                              ? "seat.half_height"
                              : "seat.full_height"
                        )
                     )
                     .withStyle(ChatFormatting.GRAY),
                  Component.literal(Texts.tr("seat.remove_tip")).withStyle(ChatFormatting.DARK_GRAY)
               ),
               var2,
               var3
            );
         }
      } else {
         ItemStack var6 = this.inventoryStack(this.inventoryAt(var2, var3));
         if (!var6.isEmpty() && var6.getItem() instanceof BlockItem) {
            var1.renderTooltip(this.font, var6, var2, var3);
         }
      }
   }
}
