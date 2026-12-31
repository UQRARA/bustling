package dev.bustling;

import java.nio.file.Path;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;

/** Fabric 1.20.1 loader facade matching Forge LoaderBridge API. */
public final class LoaderBridge {
    private LoaderBridge() {}

    public static boolean isClient() {
        return FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT;
    }

    public static Path configDir() {
        return FabricLoader.getInstance().getConfigDir();
    }

    public static boolean isModLoaded(String modId) {
        if (modId == null || modId.isEmpty()) return false;
        FabricLoader loader = FabricLoader.getInstance();
        if (loader.isModLoaded(modId)) return true;
        if ("sodium".equals(modId)) {
            return loader.isModLoaded("embeddium") || loader.isModLoaded("rubidium");
        }
        if ("iris".equals(modId)) {
            return loader.isModLoaded("oculus");
        }
        return false;
    }
}
