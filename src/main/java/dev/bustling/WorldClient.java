package dev.bustling;

import net.minecraft.client.Minecraft;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.common.MinecraftForge;

public final class WorldClient {
    private static boolean busRegistered;
    private WorldClient() {}

    public static void registerBus(IEventBus bus) {
        if (!busRegistered) {
            busRegistered = true;
            bus.addListener(ToolModels::register);
            bus.addListener(ToolModels::wrapDeviceCarrier);
            bus.addListener(ToolModels::bakingCompleted);
        }
    }

    public static void install() {
        WorldSystem.load();
        WorldHooks.openPanel = WorldClient::openWorldPanel;
        WorldHooks.openDiffuser = DiffuserScreen::open;
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, ClientToolInput::use);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, ClientToolInput::scroll);
        MinecraftForge.EVENT_BUS.addListener(ClientToolInput::tick);
        MinecraftForge.EVENT_BUS.addListener(WorldClient::onLogin);
        MinecraftForge.EVENT_BUS.addListener(WorldClient::onLogout);
        MinecraftForge.EVENT_BUS.addListener(DiffuserClient::draw);
        MinecraftForge.EVENT_BUS.addListener(NodeTool::draw);
        MinecraftForge.EVENT_BUS.addListener(OpenBoundaryRenderer::draw);
        MinecraftForge.EVENT_BUS.addListener(InfoPointTool::draw);
        MinecraftForge.EVENT_BUS.addListener(PathContinuation::key);
        MinecraftForge.EVENT_BUS.addListener(NodeTool::tick);
        MinecraftForge.EVENT_BUS.addListener(NodeTool::key);
        MinecraftForge.EVENT_BUS.addListener(WandLaser::draw);
        MinecraftForge.EVENT_BUS.addListener(PasteEffects::draw);
        MinecraftForge.EVENT_BUS.addListener(ToolParticles::tick);
        MinecraftForge.EVENT_BUS.addListener(CrowdNavigation::tick);
        MinecraftForge.EVENT_BUS.addListener(ClientCrowdStore::tick);
        MinecraftForge.EVENT_BUS.addListener(YsmClientModels::tick);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, YsmClientModels::hideNameTag);
        MinecraftForge.EVENT_BUS.addListener(ToolMotion::advance);
        MinecraftForge.EVENT_BUS.addListener(DwellHud::render);
        MinecraftForge.EVENT_BUS.addListener(ToolAim::beginFrame);
        WorldSystem.onRuntimeReset = WorldClient::clear;
    }

    private static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        ClientCrowdStore.resetSession();
        ClientCrowdStore.openWorld(Minecraft.getInstance());
        ClientSkinPacks.reload();
    }
    private static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        NodeTool.clear();
        PathContinuation.clear();
        PointCoverage.clear();
        PasteEffects.clear();
        ClientSkinPacks.clearRemote();
        YsmClientModels.clear();
        ClientCrowdStore.resetSession();
    }

    private static void openWorldPanel() {
        ToolSounds.gear();
        ToolParticles.startWorldRing();
        WorldScreen.open();
    }

    public static void clear() {
        CrowdPresence.clear();
        WandLaser.clear();
        PasteEffects.clear();
        ToolParticles.clear();
        CrowdNavigation.clear();
        CrowdEquipmentRender.clear();
        PointInfluence.clear();
        CrowdFootsteps.clear();
        MobMotion.clear();
        YsmClientModels.clearProxies();
        RenderPolicy.clear();
        CachedShadowCaster.clear();
        CrowdRenderer.clearRuntime();
    }
}
