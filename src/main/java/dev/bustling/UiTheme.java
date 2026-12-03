package dev.bustling;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.TreeSet;

public final class UiTheme {
   public static int area = 8835030;
   public static int path = 15191943;
   public static int walk = 9883556;
   public static int delete = 15178384;
   public static int panel = 3818321;
   public static int card = 4542303;
   public static int field = 2765117;
   public static int list = 2699323;
   public static int outline = 1514274;
   public static int bevel = 7042696;
   public static int shade = 2501943;
   public static int button = 4937062;
   public static int hover = 5924217;
   public static int text = 15920870;
   public static int muted = 12173774;
   public static int dim = 10134450;
   public static int copper = 13084031;
   public static double selectedFactor = 0.72;
   private static long nextCheck;
   private static long stamp = Long.MIN_VALUE;
   private static boolean loadedOnce;
   private static final String DEFAULTS = "# 熙熙攘攘 · 柔和像素 UI 主题（v4 · 深色）\n# 颜色接受 #RRGGBB / RRGGBB / 0xRRGGBB；非法值会回退到默认。\n# 打开任意面板时约每秒热重载一次。\ntheme.version=4\n\n# —— 模式强调色 ——\narea.banner=#86CFD6\npath.banner=#E7CF87\nwalk.banner=#96CFA4\ndelete.banner=#E79A90\n\n# —— 面板 / 表面 ——\npanel.background=#3A4351\ncard.background=#454F5F\ninput.background=#2A313D\nlist.background=#29303B\npanel.outline=#171B22\npanel.bevel=#6B7688\npanel.shade=#262D37\nbutton.normal=#4B5566\nbutton.hover=#5A6579\n\n# —— 文字 ——\ntext.color=#F2EEE6\ntext.muted=#B9C1CE\ntext.dim=#9AA3B2\n\n# —— 装饰 ——\ncopper.line=#C7A57F\n\n# 选中态叠加强度 0.25–0.95\nbutton.selectedFactor=0.72\n";

   public static Path file() {
      return ToolConfig.file().resolveSibling("bustling-ui.properties");
   }

   // $VF: Could not inline inconsistent finally blocks
   // Please report this to the Vineflower issue tracker, at https://github.com/Vineflower/vineflower/issues with a copy of the class file (if you have the rights to distribute it!)
   public static void reloadIfChanged() {
      long var0 = System.nanoTime();
      if (var0 >= nextCheck) {
         nextCheck = var0 + 1000000000L;

         try {
            Path var2 = file();
            if (!Files.exists(var2)) {
               Files.createDirectories(var2.getParent());
               Files.writeString(
                  var2,
                  "# 熙熙攘攘 · 柔和像素 UI 主题（v4 · 深色）\n# 颜色接受 #RRGGBB / RRGGBB / 0xRRGGBB；非法值会回退到默认。\n# 打开任意面板时约每秒热重载一次。\ntheme.version=4\n\n# —— 模式强调色 ——\narea.banner=#86CFD6\npath.banner=#E7CF87\nwalk.banner=#96CFA4\ndelete.banner=#E79A90\n\n# —— 面板 / 表面 ——\npanel.background=#3A4351\ncard.background=#454F5F\ninput.background=#2A313D\nlist.background=#29303B\npanel.outline=#171B22\npanel.bevel=#6B7688\npanel.shade=#262D37\nbutton.normal=#4B5566\nbutton.hover=#5A6579\n\n# —— 文字 ——\ntext.color=#F2EEE6\ntext.muted=#B9C1CE\ntext.dim=#9AA3B2\n\n# —— 装饰 ——\ncopper.line=#C7A57F\n\n# 选中态叠加强度 0.25–0.95\nbutton.selectedFactor=0.72\n",
                  StandardCharsets.UTF_8
               );
            }

            long var3 = Files.getLastModifiedTime(var2).toMillis();
            if (loadedOnce && var3 == stamp) {
               return;
            }

            Properties var5 = new Properties();
            try (BufferedReader reader = Files.newBufferedReader(var2, StandardCharsets.UTF_8)) {
               var5.load(reader);
            }

            if (var5.getProperty("theme.version") == null
               || var5.getProperty("theme.version").equals("1")
               || var5.getProperty("theme.version").equals("2")
               || var5.getProperty("theme.version").equals("3")) {
               migrate(var2, var5);
               var3 = Files.getLastModifiedTime(var2).toMillis();
            }

            area = color(var5, "area.banner", 8835030);
            path = color(var5, "path.banner", 15191943);
            walk = color(var5, "walk.banner", 9883556);
            delete = color(var5, "delete.banner", 15178384);
            panel = color(var5, "panel.background", 3818321);
            card = color(var5, "card.background", 4542303);
            field = color(var5, "input.background", 2765117);
            list = color(var5, "list.background", 2699323);
            outline = color(var5, "panel.outline", 1514274);
            bevel = color(var5, "panel.bevel", 7042696);
            shade = color(var5, "panel.shade", 2501943);
            button = color(var5, "button.normal", 4937062);
            hover = color(var5, "button.hover", 5924217);
            text = color(var5, "text.color", 15920870);
            muted = color(var5, "text.muted", 12173774);
            dim = color(var5, "text.dim", 10134450);
            copper = color(var5, "copper.line", 13084031);
            double var18 = parseFactor(var5.getProperty("button.selectedFactor", "0.72"));
            selectedFactor = var18;
            stamp = var3;
            loadedOnce = true;
         } catch (IllegalArgumentException | IOException var17) {
            System.err.println("[Bustling UI] 无法读取主题，沿用当前颜色: " + var17.getMessage());
         }
      }
   }

   private static void migrate(Path var0, Properties var1) throws IOException {
      Properties var2 = new Properties();
      var2.load(
         new StringReader(
            "# 熙熙攘攘 · 柔和像素 UI 主题（v4 · 深色）\n# 颜色接受 #RRGGBB / RRGGBB / 0xRRGGBB；非法值会回退到默认。\n# 打开任意面板时约每秒热重载一次。\ntheme.version=4\n\n# —— 模式强调色 ——\narea.banner=#86CFD6\npath.banner=#E7CF87\nwalk.banner=#96CFA4\ndelete.banner=#E79A90\n\n# —— 面板 / 表面 ——\npanel.background=#3A4351\ncard.background=#454F5F\ninput.background=#2A313D\nlist.background=#29303B\npanel.outline=#171B22\npanel.bevel=#6B7688\npanel.shade=#262D37\nbutton.normal=#4B5566\nbutton.hover=#5A6579\n\n# —— 文字 ——\ntext.color=#F2EEE6\ntext.muted=#B9C1CE\ntext.dim=#9AA3B2\n\n# —— 装饰 ——\ncopper.line=#C7A57F\n\n# 选中态叠加强度 0.25–0.95\nbutton.selectedFactor=0.72\n"
         )
      );
      String[][] var3 = new String[][]{
         {"area.banner", "4B8C92"},
         {"path.banner", "A58040"},
         {"walk.banner", "5B8C68"},
         {"delete.banner", "B66F68"},
         {"panel.background", "E1E3E5"},
         {"card.background", "EBEDEF"},
         {"input.background", "F5F6F7"},
         {"list.background", "ECEFF1"},
         {"panel.outline", "9CA4AA"},
         {"panel.bevel", "FFFFFF"},
         {"panel.shade", "BDC3C8"},
         {"button.normal", "F1F3F4"},
         {"button.hover", "D7DFE3"},
         {"text.color", "2E373D"},
         {"text.muted", "53616B"},
         {"text.dim", "7B838A"},
         {"copper.line", "A49A88"}
      };

      for (String[] var4 : var3) {
         boolean var8 = !var4[0].endsWith(".banner") && !var4[0].equals("copper.line");
         if (var8 || var1.getProperty(var4[0]) == null || color(var1, var4[0], -1) == Integer.parseInt(var4[1], 16)) {
            var1.setProperty(var4[0], var2.getProperty(var4[0]));
         }
      }

      for (String var14 : var2.stringPropertyNames()) {
         if (var1.getProperty(var14) == null) {
            var1.setProperty(var14, var2.getProperty(var14));
         }
      }

      var1.setProperty("theme.version", "4");
      Path var15 = var0.resolveSibling(var0.getFileName() + ".pre-v4");
      if (!Files.exists(var15)) {
         Files.copy(var0, var15);
      }

      StringBuilder var17 = new StringBuilder("# Bustling pixel UI v4; previous theme saved in .pre-v4\n");

      for (String var18 : new TreeSet<>(var1.stringPropertyNames())) {
         Properties var20 = new Properties();
         var20.setProperty(var18, var1.getProperty(var18));
         StringWriter var9 = new StringWriter();
         var20.store(var9, null);

         String[] var13;
         for (String var10 : var13 = var9.toString().split("\\R")) {
            if (!var10.startsWith("#")) {
               var17.append(var10).append('\n');
            }
         }
      }

      Files.writeString(var0, var17, StandardCharsets.UTF_8);
   }

   private static double parseFactor(String var0) {
      try {
         double var1 = Double.parseDouble(var0.trim());
         return Double.isFinite(var1) && var1 >= 0.25 && var1 <= 0.95 ? var1 : 0.72;
      } catch (Exception var3) {
         return 0.72;
      }
   }

   private static int color(Properties var0, String var1, int var2) {
      String var3 = var0.getProperty(var1, "").trim();
      if (var3.isEmpty()) {
         return var2;
      } else {
         if (var3.startsWith("#")) {
            var3 = var3.substring(1);
         } else if (var3.startsWith("0x") || var3.startsWith("0X")) {
            var3 = var3.substring(2);
         }

         return !var3.matches("[0-9a-fA-F]{6}") ? var2 : Integer.parseInt(var3, 16);
      }
   }

   public static int lighten(int var0, double var1) {
      int var3 = var0 >> 16 & 0xFF;
      int var4 = var0 >> 8 & 0xFF;
      int var5 = var0 & 0xFF;
      var3 = (int)(var3 + (255 - var3) * var1);
      var4 = (int)(var4 + (255 - var4) * var1);
      var5 = (int)(var5 + (255 - var5) * var1);
      return clamp255(var3) << 16 | clamp255(var4) << 8 | clamp255(var5);
   }

   public static int darken(int var0, double var1) {
      return shade(var0, 1.0 - var1);
   }

   public static int shade(int var0, double var1) {
      int var3 = (int)((var0 >> 16 & 0xFF) * var1);
      int var4 = (int)((var0 >> 8 & 0xFF) * var1);
      int var5 = (int)((var0 & 0xFF) * var1);
      return clamp255(var3) << 16 | clamp255(var4) << 8 | clamp255(var5);
   }

   public static int mix(int var0, int var1, double var2) {
      int var4 = (int)((var0 >> 16 & 0xFF) + ((var1 >> 16 & 0xFF) - (var0 >> 16 & 0xFF)) * var2);
      int var5 = (int)((var0 >> 8 & 0xFF) + ((var1 >> 8 & 0xFF) - (var0 >> 8 & 0xFF)) * var2);
      int var6 = (int)((var0 & 0xFF) + ((var1 & 0xFF) - (var0 & 0xFF)) * var2);
      return clamp255(var4) << 16 | clamp255(var5) << 8 | clamp255(var6);
   }

   public static int alpha(int var0, int var1) {
      return (var1 & 0xFF) << 24 | var0 & 16777215;
   }

   private static int clamp255(int var0) {
      return var0 < 0 ? 0 : (var0 > 255 ? 255 : var0);
   }

   private UiTheme() {
   }
}
