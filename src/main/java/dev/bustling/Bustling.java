package dev.bustling;

import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod("bustling")
public final class Bustling {
   public static final String MODID = "bustling";
   public static final Logger LOGGER = LoggerFactory.getLogger("Bustling");

   public Bustling() {
      IEventBus var1 = net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus();
      CrowdItems.register(var1);
      CommonInit.init(var1);
      if (FMLEnvironment.dist.isClient()) {
         ClientInit.init(var1);
      }

      LOGGER.info("[Bustling] loaded (client-only crowd renderer)");
   }
}
