package dev.bustling;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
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
        CrowdRagdolls.install();
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> CrowdRagdolls.onLoadComplete());
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> onLogin(client));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> onLogout());
        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            refreshWorldMode();
            NodeTool.tick();
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            ClientToolInput.tick();
            ToolParticles.tick();
            CrowdNavigation.tick();
            CrowdUmbrellas.tick();
            CrowdRagdolls.tick();
            ClientCrowdStore.tick();
            YsmClientModels.tick();
        });
        WorldRenderEvents.START.register(context -> {
            CrowdPresence.begin(context);
            ToolMotion.advance();
            ToolAim.beginFrame();
        });
        WorldRenderEvents.AFTER_ENTITIES.register(context -> {
            CrowdRagdolls.render(context);
            DiffuserClient.draw(context);
            NodeTool.draw(context);
            OpenBoundaryRenderer.draw(context);
            WandLaser.draw(context);
        });
        WorldRenderEvents.AFTER_TRANSLUCENT.register(context -> {
            CrowdRagdolls.renderTranslucent(context);
            InfoPointTool.draw(context);
        });
        WorldRenderEvents.LAST.register(PasteEffects::draw);
        HudRenderCallback.EVENT.register((graphics, tickDelta) -> {
            DwellHud.render(graphics);
            ModPerfHud.onRenderGui(graphics);
        });
        WorldSystem.onRuntimeReset = WorldClient::clear;
        WorldSystem.onRagdollCombatToggled = LayoutPayloads::sendRagdollCombatMode;
        CrowdNavigation.perfTickHook = ModPerfHud::addCpuTickNs;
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
    }

    private static void onLogout() {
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
        CrowdUmbrellas.clear();
        ClientSkinPacks.clearRemote();
        YsmClientModels.clear();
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
        ToolParticles.clear();
        CrowdNavigation.clear();
        CrowdEquipmentRender.clear();
        CrowdUmbrellas.clear();
        PointInfluence.clear();
        InvertedZones.clear();
        CrowdFootsteps.clear();
        MobMotion.clear();
        YsmClientModels.clearProxies();
        RenderPolicy.clear();
        CachedShadowCaster.clear();
        CrowdRenderer.clearRuntime();
        ModPerfHud.resetMetrics();
    }
}
