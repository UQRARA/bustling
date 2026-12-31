package dev.bustling;

import net.fabricmc.api.ModInitializer;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class Bustling implements ModInitializer {
    public static final String MODID = "bustling";
    public static final Logger LOGGER = LoggerFactory.getLogger("Bustling");
    private static volatile MinecraftServer server;

    static MinecraftServer server() { return server; }
    static void setServer(MinecraftServer next) { server = next; }

    @Override
    public void onInitialize() {
        WorldItems.register();
        CommonInit.init();
        LOGGER.info("[Bustling] loaded (Fabric 1.20.1)");
    }
}
