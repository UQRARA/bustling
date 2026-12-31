package dev.bustling;

import java.nio.file.Path;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLPaths;

/** Thin Forge 1.20.1 loader facade so shared 1.20.1 classes compile identically on Forge and Fabric. */
final class LoaderBridge {
    private LoaderBridge() {}

    static boolean isClient() {
        return FMLEnvironment.dist.isClient();
    }

    static Path configDir() {
        return FMLPaths.CONFIGDIR.get();
    }

    static boolean isModLoaded(String modId) {
        if (modId == null || modId.isEmpty()) return false;
        ModList ml = ModList.get();
        if (ml == null) return false;
        if ("sodium".equals(modId)) {
            return ml.isLoaded("embeddium") || ml.isLoaded("rubidium") || ml.isLoaded("sodium");
        }
        if ("iris".equals(modId)) {
            return ml.isLoaded("oculus") || ml.isLoaded("iris");
        }
        return ml.isLoaded(modId);
    }

    static boolean isModLoadedExact(String modId) {
        ModList ml = ModList.get();
        return ml != null && ml.isLoaded(modId);
    }
}
