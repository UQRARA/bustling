package dev.bustling;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.Minecraft;

public final class WorldClient {
    private WorldClient() {}

    public static void install() {
        WorldSystem.load();
        SpawnPoints.mobLabelResolver = EditScreen::mobName;
        SpawnPoints.trResolver = Texts::tr;
        ObjectEntries.clientDropGroup = MobMotion::dropGroup;
        SablePlots.clientCompatDisabled = WorldSystem::isCompatDisabled;
        WorldHooks.openPanel = WorldClient::openWorldPanel;
        WorldHooks.openDiffuser = DiffuserScreen::open;
        SoundDeviceShapes.clientMountLookup = ToolModels::clientSoundMount;
        WantedTracker.CLIENT.setScopeResolver((emitter, x, z) ->
                JurisdictionZones.scopeKey(CrowdData.EMITTERS, emitter, x, z));
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> onLogin(client));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> onLogout());
        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            refreshWorldMode();
            NodeTool.tick();
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            ClientToolInput.tick();
            SoundDevicePlayer.tick();
            JurisdictionClient.tick();
            ToolParticles.tick();
            CrowdNavigation.tick();
            CrowdDynamicLights.tick();
            CrowdUmbrellas.tick();
            CrowdRagdolls.tick();
            ClientCrowdStore.tick();
            YsmClientModels.tick();
            NativeAnimLayer.tick();
        });
        WorldRenderEvents.START.register(context -> {
            ToolMotion.advance();
            ToolAim.beginFrame();
        });
        WorldRenderEvents.AFTER_ENTITIES.register(CrowdRagdolls::render);
        WorldRenderEvents.AFTER_TRANSLUCENT.register(ShaderOverlayPass::drawAfterTranslucent);
        WorldRenderEvents.LAST.register(ShaderOverlayPass::drawPasteAfterTranslucent);
        HudRenderCallback.EVENT.register((graphics, tickDelta) -> {
            DwellHud.render(graphics);
            ModPerfHud.onRenderGui(graphics);
        });
        CrowdRagdolls.install();
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STARTED.register(
                client -> CrowdRagdolls.onLoadComplete());
        WorldSystem.onRuntimeReset = WorldClient::clear;
        WorldSystem.onRagdollCombatToggled = LayoutPayloads::sendRagdollCombatMode;
        CrowdNavigation.perfTickHook = ModPerfHud::addCpuTickNs;
        SoundDevicePlayer.ensureSoundsDir();
    }

    static void refreshWorldMode() {
        Minecraft mc = Minecraft.getInstance();
        WorldSystem.setLocalWorld(mc.level != null && ServerCrowdCompute.localWorld(mc.getSingleplayerServer()));
    }

    private static void onLogin(Minecraft client) {
        refreshWorldMode();
        ClientCrowdStore.resetSession();
        ClientCrowdStore.openWorld(client);
        ClientSkinPacks.reload();
        SoundDevicePlayer.reloadCatalog();
    }

    private static void onLogout() {
        FabricPackets.Client.clearFeatures();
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
