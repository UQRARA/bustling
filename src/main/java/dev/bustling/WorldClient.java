package dev.bustling;

import net.minecraft.client.Minecraft;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;

public final class WorldClient {
    private WorldClient() {}

    public static void install() {
        WorldSystem.load();
        WorldHooks.openPanel = WorldClient::openWorldPanel;
        WorldHooks.openDiffuser = DiffuserScreen::open;
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> onLogin(client));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> onLogout());
        ClientTickEvents.START_CLIENT_TICK.register(client -> NodeTool.tick());
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            ClientToolInput.tick();
            ToolParticles.tick();
            CrowdNavigation.tick();
            ClientCrowdStore.tick();
            YsmClientModels.tick();
        });
        WorldRenderEvents.START.register(context -> {
            ToolMotion.advance();
            ToolAim.beginFrame();
        });
        WorldRenderEvents.AFTER_ENTITIES.register(context -> {
            DiffuserClient.draw(context);
            NodeTool.draw(context);
            OpenBoundaryRenderer.draw(context);
            WandLaser.draw(context);
        });
        WorldRenderEvents.AFTER_TRANSLUCENT.register(InfoPointTool::draw);
        WorldRenderEvents.LAST.register(PasteEffects::draw);
        HudRenderCallback.EVENT.register((graphics, tickDelta) -> DwellHud.render(graphics));
        WorldSystem.onRuntimeReset = WorldClient::clear;
    }

    private static void onLogin(Minecraft client) {
        ClientCrowdStore.resetSession();
        ClientCrowdStore.openWorld(client);
        ClientSkinPacks.reload();
    }

    private static void onLogout() {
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
