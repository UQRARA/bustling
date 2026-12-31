package dev.bustling;

import dev.bustling.UiScissor.Scope;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.fml.ModList;

final class ModSupportTab {
   private static final int COLS = 2;
   private int cardH;
   private static final int ROW_GAP = 3;
   static final List<ModSupportTab.ModEntry> COMPAT_MODS = List.of(
      new ModSupportTab.ModEntry(NativeAnimLayer.COMPAT_ID, "anim_layer", 5, 8116367),
      new ModSupportTab.ModEntry("yes_steve_model", "ysm", 5, 5170872),
      new ModSupportTab.ModEntry("realisticcruelty", "realisticcruelty", 2, 14703965),
      new ModSupportTab.ModEntry("customnpcs", "customnpcs", 24, 6862847),
      new ModSupportTab.ModEntry("sable", "sable", 0, 8177896),
      new ModSupportTab.ModEntry("create", "create", 41, 15122780),
      new ModSupportTab.ModEntry("voxy", "voxy", 33, 9295484),
      new ModSupportTab.ModEntry("xaeroworldmap", "xaeroworldmap", 43, 7328930)
   );
   private final UiScrollArea scrollArea = new UiScrollArea(19);
   private UiRect summaryRect = UiRect.EMPTY;
   private UiRect gridViewport = UiRect.EMPTY;
   private ModSupportTab.ModEntry hovered;

   private static boolean isInstalled(ModList var0, ModSupportTab.ModEntry var1) {
      return NativeAnimLayer.COMPAT_ID.equals(var1.modId())
         ? NativeAnimLayer.isAvailable()
         : var0 != null && var0.isLoaded(var1.modId());
   }

   static int loadedCount() {
      int var0 = 0;
      ModList var1 = ModList.get();

      for (ModSupportTab.ModEntry var3 : COMPAT_MODS) {
         if (isInstalled(var1, var3) && active(var3.modId())) {
            var0++;
         }
      }

      return var0;
   }

   private static boolean active(String id){
      return !WorldSystem.isCompatDisabled(id);
   }

   void layout(UiRect area) {
      int rows = (COMPAT_MODS.size()+COLS-1)/COLS;
      summaryRect = area.topSlice(13);
      gridViewport = area.trimTop(13, 4);
      int gaps = (rows-1)*ROW_GAP;
      cardH = Math.max(16, (gridViewport.h()-gaps)/rows);
      scrollArea.configure(gridViewport, rows*cardH+gaps);
   }

   private UiRect cardRect(int index) {
      UiRect body = scrollArea.contentRect();
      UiRect col = body.columns(COLS, 5)[index%COLS];
      int y = body.y() + index/COLS*(cardH+ROW_GAP) - scrollArea.scroll();
      return UiRect.of(col.x(), y, col.w(), cardH);
   }

   boolean mouseScrolled(double var1, double var3, double var5, double var7) {
      return this.scrollArea.mouseScrolled(var1, var3, var7);
   }

   boolean mouseClicked(double var1, double var3, int var5) {
      if (var5 == 0 && this.gridViewport.contains(var1, var3)) {
         ModList var6 = ModList.get();

         for (int var7 = 0; var7 < COMPAT_MODS.size(); var7++) {
            ModSupportTab.ModEntry var8 = COMPAT_MODS.get(var7);
            if (this.cardRect(var7).contains(var1, var3)) {
               if (!isInstalled(var6, var8)) {
                  return true;
               }

               boolean var9 = WorldSystem.toggleCompat(var8.modId());
               if (NativeAnimLayer.COMPAT_ID.equals(var8.modId())) {
                  if (var9) {
                     NativeAnimLayer.resetFailure();
                  } else {
                     NativeAnimLayer.clearProxies();
                  }
               }
               ToolSounds.step(var9);
               if ("sable".equals(var8.modId()) && !var9) {
                  SableObstacles.CLIENT.clear();
               }

               if ("create".equals(var8.modId()) && !var9) {
                  CreateObstacles.CLIENT.clear();
               }

               if ("yes_steve_model".equals(var8.modId()) && !var9) {
                  YsmClientModels.clearProxies();
               }

               return true;
            }
         }
      }

      return false;
   }

   void drawContent(GuiGraphics g,int mx,int my,int accent) {
      hovered = null;
      Font font = Minecraft.getInstance().font;
      String hint = Texts.tr("world.support_hover_hint");
      String title = Texts.tr("world.support_summary", loadedCount(), COMPAT_MODS.size());
      UiKit.text(g,UiKit.ellipsis(font,title,summaryRect.w()),summaryRect.x(),summaryRect.y()+2,UiTheme.muted);
      if(font.width(hint)+font.width(title)+8<=summaryRect.w())
         UiKit.textRight(g,hint,summaryRect.right(),summaryRect.y()+2,UiTheme.dim);
      ModList mods = ModList.get();
      boolean inside = gridViewport.contains(mx,my);
      try(Scope ignored = UiScissor.push(g,scrollArea.contentRect())) {
         for(int i=0; i<COMPAT_MODS.size(); ++i) {
            ModEntry mod = COMPAT_MODS.get(i);
            UiRect row = cardRect(i);
            if(row.bottom()<=gridViewport.y() || row.y()>=gridViewport.bottom()) continue;
            boolean installed = isInstalled(mods,mod);
            boolean on = installed && active(mod.modId());
            boolean hover = inside && row.contains(mx,my);
            if(hover) hovered=mod;
            int x=row.x(), y=row.y(), w=row.w(), h=row.h(), cy=y+h/2;
            int color=on ? 0x79BD9E : installed ? 0xDEAC66 : UiTheme.dim;
            int bg=UiTheme.mix(UiTheme.card,on ? color : UiTheme.field, on ? .15 : .28);
            UiKit.fillA(g,x,y,w,h,bg,238);
            UiKit.fillA(g,x+1,y,w-2,1,UiTheme.bevel,112);
            UiKit.fillA(g,x+1,y+h-1,w-2,1,UiTheme.shade,172);
            if(installed) UiKit.fillA(g,x+1,y+2,2,h-4,color,220);
            if(hover) g.renderOutline(x,y,w,h,0xff000000|(installed?accent:UiTheme.muted));
            String state=Texts.tr(on?"world.support_active":installed?"world.support_disabled":"world.support_missing");
            int available=w-21-9-font.width(state);
            String key="world.support."+mod.key();
            String label=Texts.tr(key+".name");
            if(font.width(label)>available) label=Texts.tr(key+".compact");
            UiKit.icon(g,mod.icon(),x+6,cy-6,installed?color:UiTheme.dim);
            UiKit.text(g,UiKit.ellipsis(font,label,available),x+21,cy-4,installed?UiTheme.text:UiTheme.muted);
            UiKit.textRight(g,state,row.right()-5,cy-4,installed?UiTheme.mix(color,UiTheme.text,.25):UiTheme.dim);
         }
      }
      scrollArea.drawChrome(g,accent);
   }

   void drawOverlay(GuiGraphics var1, int var2, int var3) {
      if (this.hovered != null) {
         boolean var4 = isInstalled(ModList.get(), this.hovered);
         boolean var5 = var4 && active(this.hovered.modId());
         String var6 = var5 ? "world.support_active" : (var4 ? "world.support_disabled" : "world.support_missing");
         int var7 = var5 ? 0xFF000000 | this.hovered.color() : (var4 ? -1529502 : UiTheme.dim);
         String var8 = Texts.tr("world.support." + this.hovered.key() + ".name") + " · " + Texts.tr(var6);
         String var9 = Texts.tr("world.support." + this.hovered.key() + ".desc");
         Font var10 = Minecraft.getInstance().font;
         var var11 = new ArrayList<net.minecraft.util.FormattedCharSequence>();
         int c1 = !var4 && UiStyle.orbit() ? 13226459 : var7;
         var11.add(Component.literal(var8).withStyle(s -> s.withColor(c1)).getVisualOrderText());
         if (NativeAnimLayer.COMPAT_ID.equals(hovered.modId())) {
            String stats = NativeAnimLayer.isAvailable()
               ? NativeAnimLayer.detectedSummary()
               : "EMF · ETF · 3D Skin Layers · Punchy Moves";
            var11.add(Component.literal(stats).withStyle(s -> s.withColor(UiTheme.muted)).getVisualOrderText());
         }
         int c2 = UiStyle.orbit() ? 15987694 : UiTheme.text;
         var11.addAll(var10.split(Component.literal(var9).withStyle(s -> s.withColor(c2)), 196));
         if (var4) {
            int c3 = UiStyle.orbit() ? 12175564 : UiTheme.muted;
            var11.add(
               Component.literal(Texts.tr(var5 ? "world.support_click_disable" : "world.support_click_enable"))
                  .withStyle(s -> s.withColor(c3))
                  .getVisualOrderText()
            );
         }

         var1.flush();
         var1.renderTooltip(var10, var11, var2, var3);
      }
   }

   record ModEntry(String modId, String key, int icon, int color) {
   }
}
