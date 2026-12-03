package dev.bustling;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import dev.bustling.ForgePackets.Registrar;
import dev.bustling.ForgePackets.Context;

public final class CommonInit {
   private CommonInit() {
   }

   public static void init(IEventBus var0) {
      SkinPackNetwork.init(var0);
      registerPayloads(ForgePackets.registration());
      IEventBus var1 = MinecraftForge.EVENT_BUS;
      var1.addListener(CommonInit::onServerStarted);
      var1.addListener(CommonInit::onPlayerJoin);
      var1.addListener(CommonInit::onServerStopping);
   }

   private static void registerPayloads(Registrar var0) {
      Registrar var1 = var0;
      var1.playToClient(SyncPayload.TYPE, SyncPayload.CODEC, (var0x, var1x) -> var1x.enqueueWork(() -> handleClient(var0x, var1x)));
      var1.playToServer(EditPayload.TYPE, EditPayload.CODEC, (var0x, var1x) -> var1x.enqueueWork(() -> handleServer(var0x.json(), var1x)));
   }

   private static void handleClient(SyncPayload var0, Context var1) {
      ClientCrowdStore.applyJson(var0.json());
   }

   private static void handleServer(String var0, Context var1) {
      if (var1.player() instanceof ServerPlayer var2) {
         ServerCrowdStore.handleClientEdit(var0, var2);
      }
   }

   private static void onServerStarted(ServerStartedEvent var0) {
      ServerCrowdStore.load();
      Bustling.LOGGER.info("[Bustling] 服务端数据: {}", ServerCrowdStore.file());
   }

   private static void onPlayerJoin(PlayerLoggedInEvent var0) {
      if (var0.getEntity() instanceof ServerPlayer var1) {
         BustlingNet.sendTo(var1);
      }
   }

   private static void onServerStopping(ServerStoppingEvent var0) {
      ServerCrowdStore.save();
   }
}
