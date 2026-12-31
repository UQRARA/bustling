package dev.bustling;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BiConsumer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

final class SkinPackScreen extends UiScreen {
   private static final int ROW_H = 18;
   private static final int ROW_PITCH = 21;
   private final Screen parent;
   private final String groupId;
   private final BiConsumer<String, String> customPick;
   private final PackPreview preview = new PackPreview();
   private List<ClientSkinPacks.Listing> rows = List.of();
   private UiRect statusRect = UiRect.EMPTY;
   private UiRect listCard = UiRect.EMPTY;
   private UiRect listInner = UiRect.EMPTY;
   private UiRect footerRule = UiRect.EMPTY;
   private int offset;
   private int visibleRows;
   private int revision;
   private boolean folderUnavailable;

   SkinPackScreen(EditScreen var1, String var2) {
      this(var1, var2, null);
   }

   SkinPackScreen(Screen var1, String var2, BiConsumer<String, String> var3) {
      super(Texts.tr("skin_pack.title"));
      this.parent = var1;
      this.groupId = var2;
      this.customPick = var3;
      ClientSkinPacks.reload();
   }

   @Override
   protected int accentColor() {
      return UiTheme.walk;
   }

   @Override
   protected int titleIcon() {
      return 5;
   }

   @Override
   protected String backgroundMode() {
      return "edit";
   }

   @Override
   protected Screen parentScreen() {
      return this.parent;
   }

   @Override
   protected boolean canReset() {
      return false;
   }

   @Override
   protected void buildWidgets() {
      this.revision = ClientSkinPacks.revision();
      this.rows = ClientSkinPacks.listings();
      UiRect var1 = this.bodyRect;
      this.statusRect = var1.topSlice(13);
      var1 = var1.trimTop(13, 4);
      UiRect var2 = var1.bottomSlice(18);
      var1 = var1.trimBottom(18, 4);
      this.footerRule = var1.bottomSlice(2);
      this.listCard = var1.trimBottom(2, 4);
      this.listInner = this.listCard.inset(5, 4);
      this.visibleRows = Math.max(1, (this.listInner.h() - 21 + 3) / 21);
      UiButton var3 = new UiButton(
         this.listInner.x(),
         this.listInner.y(),
         this.listInner.w(),
         18,
         Texts.tr("ysm_pack.title"),
         40,
         UiButton.Style.BUTTON,
         () -> Minecraft.getInstance().setScreen(new YsmPackScreen(this, this.parent, this.groupId, "", this.customPick))
      );
      var3.accent(this.accent).tip(Texts.tr("ysm_pack.open_tip"));
      var3.lock(!YsmClientModels.available(), Texts.tr("ysm_pack.unavailable"));
      this.addRenderableWidget(var3);
      this.offset = Compat1201.clamp((long)this.offset, 0, this.maxOffset());
      CrowdData.Emitter var4 = EditTool.selected();
      Font var5 = Minecraft.getInstance().font;

      for (int var6 = 0; var6 < this.visibleRows && var6 + this.offset < this.rows.size(); var6++) {
         ClientSkinPacks.Listing var7 = this.rows.get(var6 + this.offset);
         String var8 = Texts.tr(var7.source().label);
         long var9 = var4 != null && var4.mobs != null ? var4.mobs.stream().filter(var1x -> var1x != null && var7.rowId().equals(var1x.id)).count() : 0L;
         String var11 = var9 == 0L ? "" : "  ×" + var9;
         String var12 = Texts.tr("skin_pack.entry", "", var8, var7.count()) + var11;
         String var13 = UiKit.ellipsis(var5, var7.name(), Math.max(0, this.listInner.w() - 32 - var5.width(var12)));
         String var14 = Texts.tr("skin_pack.entry", var13, var8, var7.count()) + var11;
         UiButton var15 = new UiButton(
            this.listInner.x(), this.listInner.y() + (var6 + 1) * 21, this.listInner.w(), 18, var14, 5, UiButton.Style.BUTTON, () -> this.addPack(var7)
         );
         var15.accent(this.accent).tip(Texts.tr("skin_pack.add_tip"));
         this.addRenderableWidget(var15);
      }

      byte var18 = 40;
      UiRect var19 = var2.trimRight(var18, 6);
      UiRect[] var20 = var19.columns(2, 4);
      int var21 = Math.min(104, var20[0].w());
      int var10 = Math.min(104, var20[1].w());
      this.addRenderableWidget(
         new UiButton(var20[0].x(), var20[0].y(), var21, 18, Texts.tr("skin_pack.open_folder"), 40, UiButton.Style.BUTTON, this::openFolder)
            .accent(this.accent)
            .tip(Texts.tr("skin_pack.open_folder_tip"))
      );
      this.addRenderableWidget(
         new UiButton(var20[0].x() + var21 + 4, var20[1].y(), var10, 18, Texts.tr("skin_pack.reload"), 17, UiButton.Style.BUTTON, ClientSkinPacks::reload)
            .accent(this.accent)
            .tip(Texts.tr("skin_pack.reload_tip"))
      );
      UiRect var22 = var2.rightSlice(var18);
      UiButton var23 = this.arrow(22, var22.x(), var22.y(), -this.visibleRows);
      UiButton var24 = this.arrow(23, var22.x() + 18 + 4, var22.y(), this.visibleRows);
      var23.lock(this.offset == 0, "");
      var24.lock(this.offset == this.maxOffset(), "");
   }

   private void openFolder() {
      try {
         Path var1 = Files.createDirectories(SkinPackFiles.root());
         Util.getPlatform().openFile((var1).toFile());
         this.folderUnavailable = false;
      } catch (RuntimeException | IOException var2) {
         this.folderUnavailable = true;
         Bustling.LOGGER.warn("Could not open the local skin pack folder", var2);
      }
   }

   private UiButton arrow(int var1, int var2, int var3, int var4) {
      return (UiButton)this.addRenderableWidget(new UiButton(var2, var3, 18, 18, "", var1, UiButton.Style.BUTTON, () -> this.scroll(var4)).accent(this.accent));
   }

   private int maxOffset() {
      return Math.max(0, this.rows.size() - this.visibleRows);
   }

   private void scroll(int var1) {
      int var2 = Compat1201.clamp((long)(this.offset + var1), 0, this.maxOffset());
      if (var2 != this.offset) {
         this.offset = var2;
         this.rebuild();
      }
   }

   private void rebuild() {
      this.clearWidgets();
      this.init();
   }

   private void addPack(ClientSkinPacks.Listing var1) {
      String var2 = var1.rowId();
      if (ClientSkinPacks.listing(var2) != null) {
         if (this.customPick != null) {
            this.customPick.accept(var2, var1.name());
            Minecraft.getInstance().setScreen(this.parent);
         } else {
            CrowdData.Emitter var3 = EditTool.selected();
            if (var3 != null && this.groupId.equals(var3.id) && !AppearanceModes.isWhite(var3)) {
               if (ObjectEntries.append(var3, var2, "", var1.name())) {
                  ObjectEntries.finishAdding(var3, 1);
                  Minecraft.getInstance().setScreen(this.parent);
               }
            }
         }
      }
   }

   public void tick() {
      super.tick();
      if (this.revision != ClientSkinPacks.revision()) {
         this.rebuild();
      }
   }

   public boolean mouseScrolled(double var1, double var3, double var7) {
      if (this.listCard.contains(var1, var3)) {
         this.scroll(-((int)Math.signum(var7)));
         return true;
      } else {
         return super.mouseScrolled(var1, var3, var7);
      }
   }

   @Override
   protected void drawContent(GuiGraphics var1, int var2, int var3, float var4) {
      int var5 = Math.max(1, (this.rows.size() + this.visibleRows - 1) / this.visibleRows);
      int var6 = Math.min(var5, this.offset / this.visibleRows + 1);
      int var7 = this.rows.isEmpty() ? 0 : UiKit.badge(var1, this.font, this.statusRect.right(), this.statusRect.y() + 1, var6 + "/" + var5, this.accent) + 6;
      String var8 = Texts.tr(
         this.folderUnavailable
            ? "skin_pack.folder_unavailable"
            : (ClientSkinPacks.loading() ? "skin_pack.loading" : (this.rows.isEmpty() ? "skin_pack.empty" : "skin_pack.select"))
      );
      UiKit.text(var1, UiKit.ellipsis(this.font, var8, Math.max(0, this.statusRect.w() - var7)), this.statusRect.x(), this.statusRect.y() + 2, UiTheme.muted);
      UiKit.sectionCard(var1, this.listCard, -1);
      UiKit.rule(var1, this.footerRule.x(), this.footerRule.y(), this.footerRule.w());
   }

   @Override
   protected void drawTooltips(GuiGraphics var1, int var2, int var3) {
      ClientSkinPacks.Listing var4 = null;
      if (this.listInner.contains(var2, var3)) {
         int var5 = var3 - this.listInner.y();
         if (var5 >= 0 && var5 % 21 < 18) {
            int var6 = var5 / 21 - 1;
            if (var6 == -1) {
               var4 = YsmClientModels.firstListing();
            } else if (var6 < this.visibleRows && var6 + this.offset < this.rows.size()) {
               var4 = this.rows.get(var6 + this.offset);
            }
         }
      }

      if (!this.preview.draw(var1, var2, var3, var4)) {
         super.drawTooltips(var1, var2, var3);
      }
   }

   @Override
   public void removed() {
      this.preview.clear();
      super.removed();
   }
}
