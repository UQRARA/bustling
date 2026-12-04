package dev.bustling;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.fabricmc.loader.api.FabricLoader;

public final class SkinLibrary {
   private static final List<SkinLibrary.Skin> SKINS = new ArrayList<>();
   private static int counter = 0;
   private static boolean loaded = false;

   private SkinLibrary() {
   }

   public static int count() {
      ensureLoaded();
      return SKINS.size();
   }

   public static List<SkinLibrary.Skin> all() {
      ensureLoaded();
      return List.copyOf(SKINS);
   }

   public static SkinLibrary.Skin byName(String var0) {
      ensureLoaded();

      for (SkinLibrary.Skin var2 : SKINS) {
         if (var2.name().equals(var0)) {
            return var2;
         }
      }

      return SKINS.isEmpty() ? null : SKINS.get(0);
   }

   public static SkinLibrary.Skin pick(long var0) {
      return SKINS.isEmpty() ? null : SKINS.get(Math.floorMod(var0, SKINS.size()));
   }

   public static void ensureLoaded() {
      if (!loaded) {
         loaded = true;
         reload();
      }
   }

   public static void reload() {
      Minecraft var0 = Minecraft.getInstance();
      if (var0 != null) {
         SKINS.clear();
         counter = 0;
         addBuiltin(var0, "steve", false);
         addBuiltin(var0, "alex", true);
         Path var1 = FabricLoader.getInstance().getConfigDir().resolve("bustling").resolve("skins");

         try {
            Files.createDirectories(var1);

            List<Path> var2;
            try (Stream<Path> var3 = Files.list(var1)) {
               var2 = var3.filter(var0x -> var0x.getFileName().toString().toLowerCase().endsWith(".png"))
                  .sorted(Comparator.comparing(var0x -> var0x.getFileName().toString()))
                  .toList();
            }

            for (Path var4 : var2) {
               try (InputStream var5 = Files.newInputStream(var4)) {
                  register(var0, var5, var4.getFileName().toString(), false);
               } catch (Exception var12) {
                  Bustling.LOGGER.warn("[Bustling] 皮肤加载失败 {}: {}", var4.getFileName(), var12.toString());
               }
            }
         } catch (Exception var13) {
            Bustling.LOGGER.warn("[Bustling] 皮肤目录不可用: {}", var13.toString());
         }

         Bustling.LOGGER.info("[Bustling] 皮肤库已加载 {} 张", SKINS.size());
      }
   }

   private static void addBuiltin(Minecraft var0, String var1, boolean var2) {
      ResourceLocation var3 = var2
         ? new ResourceLocation("textures/entity/player/slim/alex.png")
         : new ResourceLocation("textures/entity/player/wide/steve.png");
      SKINS.add(new SkinLibrary.Skin(var1, var3, var2));
   }

   private static void register(Minecraft var0, InputStream var1, String var2, boolean var3) throws Exception {
      NativeImage var4 = NativeImage.read(var1);
      DynamicTexture var5 = new DynamicTexture(var4);
      String var6 = var2.toLowerCase().replaceAll("[^a-z0-9_.-]", "_");
      ResourceLocation var7 = new ResourceLocation("bustling", "skins/" + counter++ + "_" + var6);
      var0.getTextureManager().register(var7, var5);
      var5.upload();
      SKINS.add(new SkinLibrary.Skin(var6, var7, var3));
   }

   public record Skin(String name, ResourceLocation texture, boolean slim) {
   }
}
