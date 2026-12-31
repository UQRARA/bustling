package dev.bustling;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

final class UiStyle {
   static final int INK = 2110276;
   static final int ORANGE = 14176800;
   static final int BLUE = 2120825;
   static final int SELECTED = -5847862;
   static final int HOVERED = -2047066;
   static final ResourceLocation ICONS = texture("orbit_icons");
   static final ResourceLocation HARDWARE = texture("orbit_hardware");
   private static final ResourceLocation GRID = texture("orbit_grid");
   private static boolean loaded;
   private static boolean light;
   private static boolean painting;
   private static final UiStyle.Palette ORBIT = new UiStyle.Palette(
      12568260,
      14080466,
      13029841,
      13489102,
      2110276,
      15067359,
      7899278,
      14343380,
      8433080,
      1123890,
      2506316,
      3755868,
      14176800,
      2120825,
      9977881,
      1599069,
      10630186
   );
   private static UiStyle.Palette previous;

   private static ResourceLocation texture(String var0) {
      return Compat1201.rl("bustling", "textures/gui/" + var0 + ".png");
   }

   private static Path file() {
      return ToolConfig.file().resolveSibling("bustling-ui-style.txt");
   }

   static void load() {
      if (!loaded) {
         loaded = true;

         try {
            if (Files.isRegularFile(file())) {
               light = "light".equals(Files.readString(file()).trim());
            }
         } catch (IOException var1) {
            Bustling.LOGGER.warn("Could not read Bustling panel style", var1);
         }
      }
   }

   static Component narration() {
      return Component.translatable(light ? "bustling.style.to_dark" : "bustling.style.to_light");
   }

   static void toggle() {
      light = !light;

      try {
         Path var0 = file();
         Files.createDirectories(var0.getParent());
         Files.writeString(var0, light ? "light\n" : "dark\n");
      } catch (IOException var1) {
         Bustling.LOGGER.warn("Panel style changed for this session only", var1);
      }
   }

   static boolean orbit() {
      return painting;
   }

   static void begin() {
      PanelSkin.begin(painting = light);
   }

   static void end() {
      PanelSkin.end();
      painting = false;
   }

   static int accent(int var0) {
      return PanelSkin.accent(var0);
   }

   static void frame(GuiGraphics var0, int var1, int var2, int var3, int var4) {
      UiKit.shadow(var0, var1, var2, var3, var4);
      UiKit.fill(var0, var1 + 1, var2 + 1, var3 - 2, var4 - 2, -5918287);
      UiKit.border(var0, var1, var2, var3, var4, 2110276, 3);
      UiKit.border(var0, var1 + 1, var2 + 1, var3 - 2, var4 - 2, UiTheme.bevel, 2);
      UiKit.fill(var0, var1 + 3, var2 + var4 - 3, var3 - 6, 2, -7759457);
      UiKit.fill(var0, var1 + 3, var2 + 3, var3 - 6, var4 - 6, 0xFF000000 | UiTheme.panel);

      for (int var5 = 0; var5 < 3; var5++) {
         UiKit.fill(var0, var1 + 10 + var5 * 7, var2 + var4 - 3, 5, 2, var5 == 0 ? -2600416 : (var5 == 1 ? -13532532 : -14402480));
      }

      for (int var6 = 0; var6 < 9; var6++) {
         UiKit.fill(var0, var1 + var3 - 12 - var6 * 3, var2 + var4 - 3, 1, 2, -12364190);
      }
   }

   static void grid(GuiGraphics var0, int var1, int var2, int var3, int var4) {
      for (int var5 = 0; var5 < var4; var5 += 216) {
         for (int var6 = 0; var6 < var3; var6 += 336) {
            var0.blit(GRID, var1 + var6, var2 + var5, 0.0F, 0.0F, Math.min(336, var3 - var6), Math.min(216, var4 - var5), 336, 216);
         }
      }
   }

   static void banner(GuiGraphics var0, int var1, int var2, int var3) {
      UiKit.fill(var0, var1, var2, var3, 18, 0xFF000000 | UiTheme.card);
      UiKit.fill(var0, var1, var2 + 17, var3, 2, -14403257);
      UiKit.fill(var0, var1, var2 + 17, var3 / 5, 2, -2272221);
      UiKit.fill(var0, var1 + var3 / 5 + 2, var2 + 17, var3 / 12, 2, -13534070);
      UiKit.fill(var0, var1 + var3 / 5, var2 + 17, 2, 2, 0xFF000000 | UiTheme.card);
      UiKit.fill(var0, var1 + var3 / 5 + 2 + var3 / 12, var2 + 17, 2, 2, 0xFF000000 | UiTheme.card);
   }

   static void key(GuiGraphics var0, int var1, int var2, int var3, int var4, UiKit.BtnState var5) {
      boolean var6 = var5 == UiKit.BtnState.ACTIVE;
      boolean var7 = var5 == UiKit.BtnState.HOVER;
      int var8 = var6 ? -5847862 : (var7 ? -2047066 : (var5 == UiKit.BtnState.DISABLED ? -4931647 : 0xFF000000 | UiTheme.button));
      UiKit.fill(var0, var1 + 1, var2 + 1, var3 - 2, var4 - 2, var8);
      UiKit.border(var0, var1, var2, var3, var4, var7 ? 14176800 : (var6 ? 2120825 : 7702156), 1);
      UiKit.fill(var0, var1 + 2, var2 + 1, var3 - 4, 1, var6 ? -8809317 : 0xFF000000 | UiTheme.bevel);
      UiKit.fill(var0, var1 + 1, var2 + var4 - 2, var3 - 2, 1, var6 ? -3482918 : -6050131);
      if (var6 && var3 > 22) {
         UiKit.fill(var0, var1 + 2, var2 + 3, 2, var4 - 6, -3192549);
      }
   }

   static void field(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5) {
      UiKit.fill(var0, var1, var2, var3, var4, 0xFF000000 | var5);
      UiKit.border(var0, var1, var2, var3, var4, 7636368, 1);
      UiKit.fill(var0, var1 + 1, var2 + 1, var3 - 2, 1, 940519755);
      UiKit.fill(var0, var1 + 1, var2 + var4 - 2, var3 - 2, 1, -2048266518);
   }

   static void toggleIcon(GuiGraphics var0, int var1, int var2, int var3, int var4, boolean var5) {
      PanelSkin.toggleIcon(var0, var1, var2, var3, var4, var5);
   }

   private record Palette(
      int panel,
      int card,
      int field,
      int list,
      int outline,
      int bevel,
      int shade,
      int button,
      int hover,
      int text,
      int muted,
      int dim,
      int copper,
      int area,
      int path,
      int walk,
      int delete
   ) {
      static UiStyle.Palette capture() {
         return new UiStyle.Palette(
            UiTheme.panel,
            UiTheme.card,
            UiTheme.field,
            UiTheme.list,
            UiTheme.outline,
            UiTheme.bevel,
            UiTheme.shade,
            UiTheme.button,
            UiTheme.hover,
            UiTheme.text,
            UiTheme.muted,
            UiTheme.dim,
            UiTheme.copper,
            UiTheme.area,
            UiTheme.path,
            UiTheme.walk,
            UiTheme.delete
         );
      }

      void apply() {
      }
   }
}
