package dev.bustling;

import java.nio.file.Path;
import java.util.Optional;
import net.minecraftforge.fml.ModContainer;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLPaths;

final class YsmSupport {
   static final String PACKAGE = "com.elfmcys.yesstevemodel.";
   static final String VERSION = "2.6.5-forge+mc1.20.1";
   private static Boolean available;

   private YsmSupport() {
   }

   static Path customFolder() {
      return FMLPaths.CONFIGDIR.get().resolve("yes_steve_model/custom");
   }

   static synchronized boolean available() {
      if (available != null) {
         return available;
      } else {
         available = false;
         Optional var0 = ModList.get().getModContainerById("yes_steve_model");
         if (var0.isEmpty()) {
            return false;
         } else if (!((ModContainer)var0.get()).getModInfo().getVersion().toString().startsWith("2.6.")) {
            Bustling.LOGGER.info("Bustling YSM integration supports {}", VERSION);
            return false;
         } else {
            try {
               available = (Boolean)type("YesSteveModel").getMethod("isAvailable").invoke(null);
            } catch (RuntimeException | LinkageError | ReflectiveOperationException var2) {
               Bustling.LOGGER.warn("Could not initialize the optional YSM integration", var2);
            }

            return available;
         }
      }
   }

   static Class<?> type(String var0) throws ClassNotFoundException {
      return Class.forName("com.elfmcys.yesstevemodel." + var0, false, YsmSupport.class.getClassLoader());
   }
}
