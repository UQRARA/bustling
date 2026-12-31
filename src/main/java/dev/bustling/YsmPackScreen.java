package dev.bustling;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

final class YsmPackScreen extends UiScreen {
   private static final int ROW_H = 18;
   private static final int ROW_PITCH = 21;
   private static final long DOUBLE_CLICK_MS = 350L;
   private final Screen parent;
   private final Screen editor;
   private final String groupId;
   private final String prefix;
   private final BiConsumer<String, String> customPick;
   private final Map<YsmPackScreen.Entry, UiButton> rowButtons = new LinkedHashMap<>();
   private final PackPreview preview = new PackPreview();
   private List<YsmPackScreen.Entry> entries = List.of();
   private YsmPackScreen.Entry selected;
   private UiButton addButton;
   private UiRect statusRect = UiRect.EMPTY;
   private UiRect listCard = UiRect.EMPTY;
   private UiRect listInner = UiRect.EMPTY;
   private UiRect footerRule = UiRect.EMPTY;
   private int revision;
   private int offset;
   private int visibleRows;
   private long lastClick;
   private boolean folderUnavailable;

   YsmPackScreen(Screen var1, Screen var2, String var3, String var4) {
      this(var1, var2, var3, var4, null);
   }

   YsmPackScreen(Screen var1, Screen var2, String var3, String var4, BiConsumer<String, String> var5) {
      super(Texts.tr("ysm_pack.title"));
      this.parent = var1;
      this.editor = var2;
      this.groupId = var3;
      this.prefix = var4;
      this.customPick = var5;
   }

   @Override
   protected boolean canReset() {
      return false;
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

   static List<YsmPackScreen.Entry> entries(List<YsmClientModels.Model> var0, String var1) {
      LinkedHashMap var2 = new LinkedHashMap();
      ArrayList var3 = new ArrayList();

      for (YsmClientModels.Model var5 : var0) {
         if (var5.id().startsWith(var1)) {
            String var6 = var5.id().substring(var1.length());
            int var7 = var6.indexOf(47);
            if (var7 < 0) {
               var3.add(new YsmPackScreen.Entry(var5.listing().name(), null, List.of(var5)));
            } else {
               String var8 = var6.substring(0, var7);
               ((Map<String, List<YsmClientModels.Model>>)var2).computeIfAbsent(var8, var0x -> new ArrayList<>()).add(var5);
            }
         }
      }

      ArrayList var9 = new ArrayList(var2.size() + var3.size());
      ((Map<String, List<YsmClientModels.Model>>)var2).forEach((var2x, var3x) -> var9.add(new YsmPackScreen.Entry(var2x, var1 + var2x + "/", List.copyOf(var3x))));
      var9.addAll(var3);
      return var9;
   }

   @Override
   protected void buildWidgets() {
      this.revision = YsmClientModels.revision();
      this.entries = entries(YsmClientModels.models(), this.prefix);
      if (this.selected != null && !this.entries.contains(this.selected)) {
         this.selected = null;
      }

      UiRect var1 = this.bodyRect;
      this.statusRect = var1.topSlice(13);
      var1 = var1.trimTop(13, 4);
      UiRect var2 = var1.bottomSlice(18);
      var1 = var1.trimBottom(18, 4);
      this.footerRule = var1.bottomSlice(2);
      this.listCard = var1.trimBottom(2, 4);
      this.listInner = this.listCard.inset(5, 4);
      this.visibleRows = Math.max(1, (this.listInner.h() + 3) / 21);
      this.offset = Compat1201.clamp((long)this.offset, 0, this.maxOffset());
      this.rowButtons.clear();
      Font var3 = Minecraft.getInstance().font;

      for (int var4 = 0; var4 < this.visibleRows && var4 + this.offset < this.entries.size(); var4++) {
         YsmPackScreen.Entry var5 = this.entries.get(var4 + this.offset);
         String var6 = var5.folder() == null ? var5.label() : Texts.tr("ysm_pack.folder_row", var5.label(), var5.models().size());
         String var7 = UiKit.ellipsis(var3, var6, Math.max(0, this.listInner.w() - 28));
         UiButton var8 = new UiButton(
            this.listInner.x(),
            this.listInner.y() + 21 * var4,
            this.listInner.w(),
            18,
            var7,
            var5.folder() == null ? 5 : 40,
            UiButton.Style.BUTTON,
            () -> this.select(var5)
         );
         var8.accent(this.accent);
         var8.tip(var5.folder() == null ? Compat1201.first(var5.models()).id() : Texts.tr("ysm_pack.folder_tip"));
         this.rowButtons.put(var5, (UiButton)this.addRenderableWidget(var8));
      }

      byte var11 = 40;
      UiRect var12 = var2.trimRight(var11, 6);
      UiRect[] var13 = var12.columns(3, 4);
      this.addButton = (UiButton)this.addRenderableWidget(
         new UiButton(var13[0].x(), var13[0].y(), var13[0].w(), 18, Texts.tr("ysm_pack.add"), 16, UiButton.Style.BUTTON, this::addSelected).accent(this.accent)
      );
      this.addRenderableWidget(
         new UiButton(var13[1].x(), var13[1].y(), var13[1].w(), 18, Texts.tr("ysm_pack.open_folder"), 40, UiButton.Style.BUTTON, this::openFolder)
            .accent(this.accent)
            .tip(Texts.tr("ysm_pack.folder_path"))
      );
      boolean var14 = Minecraft.getInstance().getSingleplayerServer() != null;
      ((UiButton)this.addRenderableWidget(
            new UiButton(
                  var13[2].x(), var13[2].y(), var13[2].w(), 18, Texts.tr("skin_pack.reload"), 17, UiButton.Style.BUTTON, YsmClientModels::reloadLocalModels
               )
               .accent(this.accent)
         ))
         .lock(!var14, Texts.tr("ysm_pack.server_reload"));
      UiRect var15 = var2.rightSlice(var11);
      this.arrow(22, var15.x(), var15.y(), -this.visibleRows).lock(this.offset == 0, "");
      this.arrow(23, var15.x() + 18 + 4, var15.y(), this.visibleRows).lock(this.offset == this.maxOffset(), "");
      this.syncSelection();
   }

   private void select(YsmPackScreen.Entry var1) {
      long var2 = Util.getMillis();
      if (var1.equals(this.selected) && var2 - this.lastClick <= 350L) {
         if (var1.folder() != null) {
            Minecraft.getInstance().setScreen(new YsmPackScreen(this, this.editor, this.groupId, var1.folder(), this.customPick));
         } else {
            this.addSelected();
         }
      } else {
         this.selected = var1;
         this.lastClick = var2;
         this.syncSelection();
      }
   }

   private void syncSelection() {
      this.rowButtons.forEach((var1, var2) -> var2.setSelected(var1.equals(this.selected)));
      this.addButton.lock(this.selected == null, Texts.tr("ysm_pack.select"));
   }

   private void addSelected() {
      if (this.selected != null) {
         if (this.customPick == null) {
            CrowdData.Emitter var3 = EditTool.selected();
            if (var3 != null && this.groupId.equals(var3.id)) {
               if (YsmClientModels.addModels(var3, this.selected.models())) {
                  Minecraft.getInstance().setScreen(this.editor);
               }
            }
         } else {
            for (YsmClientModels.Model var2 : this.selected.models()) {
               this.customPick.accept(var2.listing().rowId(), var2.listing().name());
            }

            Minecraft.getInstance().setScreen(this.editor);
         }
      }
   }

   private void openFolder() {
      try {
         Util.getPlatform().openFile((Files.createDirectories(YsmSupport.customFolder())).toFile());
         this.folderUnavailable = false;
      } catch (RuntimeException | IOException var2) {
         this.folderUnavailable = true;
         Bustling.LOGGER.warn("Could not open the YSM model folder", var2);
      }
   }

   private int maxOffset() {
      return Math.max(0, this.entries.size() - this.visibleRows);
   }

   private UiButton arrow(int var1, int var2, int var3, int var4) {
      return (UiButton)this.addRenderableWidget(new UiButton(var2, var3, 18, 18, "", var1, UiButton.Style.BUTTON, () -> this.scroll(var4)).accent(this.accent));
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

   public void tick() {
      super.tick();
      if (this.revision != YsmClientModels.revision()) {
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
      int var5 = Math.max(1, (this.entries.size() + this.visibleRows - 1) / this.visibleRows);
      int var6 = Math.min(var5, this.offset / this.visibleRows + 1);
      int var7 = this.entries.isEmpty()
         ? 0
         : UiKit.badge(var1, this.font, this.statusRect.right(), this.statusRect.y() + 1, var6 + "/" + var5, this.accent) + 6;
      String var8 = this.folderUnavailable
         ? Texts.tr("skin_pack.folder_unavailable")
         : (this.entries.isEmpty() ? Texts.tr("ysm_pack.empty") : (this.prefix.isEmpty() ? Texts.tr("ysm_pack.select") : this.prefix));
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
            int var6 = var5 / 21;
            if (var6 < this.visibleRows && var6 + this.offset < this.entries.size()) {
               var4 = Compat1201.first(this.entries.get(var6 + this.offset).models()).listing();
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

   record Entry(String label, String folder, List<YsmClientModels.Model> models) {
   }
}
