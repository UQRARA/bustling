package dev.bustling;
import net.minecraftforge.event.TickEvent;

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
            bus.addListener(CrowdRagdolls::onLoadComplete);
        }
    }

    public static void install() {
        WorldSystem.load();
        SpawnPoints.mobLabelResolver = EditScreen::mobName;
        SpawnPoints.trResolver = Texts::tr;
        ObjectEntries.clientDropGroup = MobMotion::dropGroup;
        SablePlots.clientCompatDisabled = WorldSystem::isCompatDisabled;
        WorldHooks.openPanel = WorldClient::openWorldPanel;
        WorldHooks.openDiffuser = DiffuserScreen::open;
        SoundDeviceShapes.clientMountLookup = ToolModels::clientSoundMount;
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, ClientToolInput::use);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, ClientToolInput::scroll);
        MinecraftForge.EVENT_BUS.addListener(ClientToolInput::key);
        MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent event) -> { if (event.phase == TickEvent.Phase.START) refreshWorldMode(); });
        MinecraftForge.EVENT_BUS.addListener(ClientToolInput::tick);
        MinecraftForge.EVENT_BUS.addListener(WorldClient::onLogin);
        MinecraftForge.EVENT_BUS.addListener(WorldClient::onLogout);
        MinecraftForge.EVENT_BUS.addListener(ShaderOverlayPass::onRenderLevelStage);
        MinecraftForge.EVENT_BUS.addListener(SoundDeviceClient::onBlockScreenEffect);
        MinecraftForge.EVENT_BUS.addListener(SoundDevicePlayer::tick);
        MinecraftForge.EVENT_BUS.addListener(PresetPreviewPopup::onScreenRenderPost);
        WantedTracker.CLIENT.setScopeResolver((emitter, x, z) -> JurisdictionZones.scopeKey(CrowdData.EMITTERS, emitter, x, z));
        MinecraftForge.EVENT_BUS.addListener(JurisdictionClient::tick);
        MinecraftForge.EVENT_BUS.addListener(DistrictTool::key);
        MinecraftForge.EVENT_BUS.addListener(InfoPointTool::key);
        MinecraftForge.EVENT_BUS.addListener(AreaPlacement::key);
        MinecraftForge.EVENT_BUS.addListener(PathContinuation::key);
        MinecraftForge.EVENT_BUS.addListener(NodeTool::tick);
        MinecraftForge.EVENT_BUS.addListener(NodeTool::key);
        MinecraftForge.EVENT_BUS.addListener(ToolParticles::tick);
        MinecraftForge.EVENT_BUS.addListener(CrowdNavigation::tick);
        MinecraftForge.EVENT_BUS.addListener(CrowdDynamicLights::tick);
        MinecraftForge.EVENT_BUS.addListener(CrowdUmbrellas::tick);
        MinecraftForge.EVENT_BUS.addListener(CrowdRagdolls::tick);
        CrowdRagdolls.install();
        MinecraftForge.EVENT_BUS.addListener(ClientCrowdStore::tick);
        MinecraftForge.EVENT_BUS.addListener(YsmClientModels::tick);
        MinecraftForge.EVENT_BUS.addListener(NativeAnimLayer::tick);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, YsmClientModels::hideNameTag);
        MinecraftForge.EVENT_BUS.addListener(ToolMotion::advance);
        MinecraftForge.EVENT_BUS.addListener(DwellHud::render);
        MinecraftForge.EVENT_BUS.addListener(ModPerfHud::onRenderGui);
        MinecraftForge.EVENT_BUS.addListener(ToolAim::beginFrame);
        WorldSystem.onRuntimeReset = WorldClient::clear;
        WorldSystem.onRagdollCombatToggled = LayoutPayloads::sendRagdollCombatMode;
        CrowdNavigation.perfTickHook = ModPerfHud::addCpuTickNs;
        SoundDevicePlayer.ensureSoundsDir();
    }

    static void refreshWorldMode() {
        Minecraft mc = Minecraft.getInstance();
        WorldSystem.setLocalWorld(mc.level != null && ServerCrowdCompute.localWorld(mc.getSingleplayerServer()));
    }

    private static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        refreshWorldMode();
        ClientCrowdStore.resetSession();
        ClientCrowdStore.openWorld(Minecraft.getInstance());
        ClientSkinPacks.reload();
        SoundDevicePlayer.reloadCatalog();
    }

    private static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        WorldSystem.setLocalWorld(false);
        WorldSystem.serverComputeActive = false;
        ClientBehavior.remote = null;
        WorldSystem.applyRagdollState(false, false);
        CrowdNavigation.savePersistentState();
        NodeTool.clear();
        InfoPointTool.clear();
        PathContinuation.clear();
        PointCoverage.clear();
        PasteEffects.clear();
        CrowdRagdolls.clear();
        WantedTracker.CLIENT.clear();
        JurisdictionClient.clear();
        DistrictTool.clear();
        CombatTargetRenderer.clear();
        CrowdDynamicLights.clear();
        CrowdUmbrellas.clear();
        ClientSkinPacks.clearRemote();
        YsmClientModels.clear();
        NativeAnimLayer.clear();
        SoundDevicePlayer.clear();
        ClientCrowdStore.resetSession();
        ModPerfHud.clearAll();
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
        CrowdRagdolls.clear();
        WantedTracker.CLIENT.clear();
        ToolParticles.clear();
        CrowdNavigation.clear();
        CombatTargetRenderer.clear();
        CrowdDynamicLights.clear();
        CrowdEquipmentRender.clear();
        CrowdUmbrellas.clear();
        PointInfluence.clear();
        InvertedZones.clear();
        CrowdFootsteps.clear();
        MobMotion.clear();
        YsmClientModels.clearProxies();
        NativeAnimLayer.clearProxies();
        RenderPolicy.clear();
        CachedShadowCaster.clear();
        CrowdRenderer.clearRuntime();
        SoundDevicePlayer.clear();
        ModPerfHud.resetMetrics();
    }
}
