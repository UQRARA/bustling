package dev.bustling;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public final class LayoutPayloads {
   private static final int MAX_ASSEMBLIES = 8;
   private static final WeakHashMap<ServerPlayer, LayoutTransfer.Assembly> EDITS = new WeakHashMap<>();
   private static final boolean DEBUG_SYNC = Boolean.getBoolean("bustling.debugSync");
   private static int sentRadius = Integer.MIN_VALUE;
   private static long nextRefresh;
   private static int sentPlayer;

   private LayoutPayloads() {
   }

   static void register(FabricPackets.Registrar var1) {
      var1.playToClient(
         LayoutPayloads.Sync.TYPE, LayoutPayloads.Sync.CODEC, (var0x, var1x) -> var1x.enqueueWork(() -> ClientCrowdStore.applyPart(var0x.part()))
      );
      var1.playToServer(LayoutPayloads.BehaviorEdit.TYPE, LayoutPayloads.BehaviorEdit.CODEC, (var0x, var1x) -> var1x.enqueueWork(() -> {
         if (var1x.player() instanceof ServerPlayer var2) {
            ServerCrowdCompute.editBehavior(var2, var0x);
         }
      }));
      var1.playToClient(
         LayoutPayloads.BehaviorState.TYPE, LayoutPayloads.BehaviorState.CODEC, (var0x, var1x) -> var1x.enqueueWork(() -> ClientBehavior.receive(var0x))
      );
      var1.playToServer(LayoutPayloads.PlayerInfluence.TYPE, LayoutPayloads.PlayerInfluence.CODEC, (var0x, var1x) -> var1x.enqueueWork(() -> {
         if (var1x.player() instanceof ServerPlayer var2) {
            ServerCrowdCompute.setInfluence(var2, var0x.radius());
         }
      }));
      var1.playToServer(LayoutPayloads.Edit.TYPE, LayoutPayloads.Edit.CODEC, (var0x, var1x) -> var1x.enqueueWork(() -> {
         if (var1x.player() instanceof ServerPlayer var2) {
            receiveEdit(var2, var0x.part());
         }
      }));
      var1.playToServer(LayoutPayloads.DoorToggle.TYPE, LayoutPayloads.DoorToggle.CODEC, (var0x, var1x) -> var1x.enqueueWork(() -> {
         if (var1x.player() instanceof ServerPlayer var2) {
            CrowdDoors.applyServer(var2, var0x.pos(), var0x.open());
         }
      }));
      var1.playToClient(
         LayoutPayloads.ServerComputeState.TYPE,
         LayoutPayloads.ServerComputeState.CODEC,
         (var0x, var1x) -> var1x.enqueueWork(() -> LayoutPayloads.ClientSync.onComputeState(var0x.enabled()))
      );
      var1.playToClient(
         LayoutPayloads.CrowdComputeSync.TYPE,
         LayoutPayloads.CrowdComputeSync.CODEC,
         (var0x, var1x) -> var1x.enqueueWork(() -> LayoutPayloads.ClientSync.onComputeSync(var0x))
      );
      var1.playToServer(
         LayoutPayloads.CrowdHitRequest.TYPE,
         LayoutPayloads.CrowdHitRequest.CODEC,
         (var0x, var1x) -> var1x.enqueueWork(
            () -> {
               if (var1x.player() instanceof ServerPlayer var2) {
                  if (DEBUG_SYNC) {
                     System.out
                        .println(
                           "[Bustling-Debug] Server recv CrowdHitRequest player="
                              + var2.getScoreboardName()
                              + " id="
                              + var0x.emitterId()
                              + " idx="
                              + var0x.actorIndex()
                              + " dmg="
                              + var0x.damage()
                        );
                  }

                  ServerCrowdCompute.handleClientHit(var2, var0x);
               }
            }
         )
      );
      var1.playToClient(
         LayoutPayloads.CrowdHitBroadcast.TYPE,
         LayoutPayloads.CrowdHitBroadcast.CODEC,
         (var0x, var1x) -> var1x.enqueueWork(() -> LayoutPayloads.ClientSync.onHitBroadcast(var0x))
      );
      var1.playToClient(
         LayoutPayloads.RagdollState.TYPE,
         LayoutPayloads.RagdollState.CODEC,
         (var0x, var1x) -> var1x.enqueueWork(() -> LayoutPayloads.ClientSync.onRagdollState(var0x))
      );
      var1.playToServer(LayoutPayloads.RagdollCombatMode.TYPE, LayoutPayloads.RagdollCombatMode.CODEC, (var0x, var1x) -> var1x.enqueueWork(() -> {
         if (var1x.player() instanceof ServerPlayer var2) {
            ServerCrowdCompute.handleClientRagdollToggle(var2, var0x.enabled());
         }
      }));
      var1.playToServer(
         LayoutPayloads.CrowdStrikeRequest.TYPE,
         LayoutPayloads.CrowdStrikeRequest.CODEC,
         (var0x, var1x) -> var1x.enqueueWork(
            () -> {
               if (var1x.player() instanceof ServerPlayer var2) {
                  if (DEBUG_SYNC) {
                     System.out
                        .println(
                           "[Bustling-Debug] Server recv CrowdStrikeRequest player="
                              + var2.getScoreboardName()
                              + " id="
                              + var0x.emitterId()
                              + " idx="
                              + var0x.actorIndex()
                              + " target="
                              + var0x.targetEntityId()
                              + " dmg="
                              + var0x.damage()
                              + " gun="
                              + var0x.isGun()
                        );
                  }

                  ServerCrowdCompute.handleWalkerStrike(var2, var0x);
               }
            }
         )
      );
      var1.playToServer(
         LayoutPayloads.CrowdGunFxRequest.TYPE,
         LayoutPayloads.CrowdGunFxRequest.CODEC,
         (var0x, var1x) -> var1x.enqueueWork(
            () -> {
               if (var1x.player() instanceof ServerPlayer var2) {
                  if (DEBUG_SYNC) {
                     System.out
                        .println(
                           "[Bustling-Debug] Server recv CrowdGunFxRequest player="
                              + var2.getScoreboardName()
                              + " id="
                              + var0x.emitterId()
                              + " idx="
                              + var0x.actorIndex()
                        );
                  }

                  ServerCrowdCompute.handleWalkerGunFx(var2, var0x);
               }
            }
         )
      );
      var1.playToClient(
         LayoutPayloads.CrowdGunFxBroadcast.TYPE,
         LayoutPayloads.CrowdGunFxBroadcast.CODEC,
         (var0x, var1x) -> var1x.enqueueWork(() -> LayoutPayloads.ClientSync.onGunFxBroadcast(var0x))
      );
   }

   static void sendClientHit(String var0, String var1, int var2, int var3, float var4, float var5, boolean var6, boolean var7, byte var8, Vec3 var9, Vec3 var10) {
      FabricPackets.sendToServer(
         new LayoutPayloads.CrowdHitRequest(
            var0 == null ? "minecraft:overworld" : var0,
            var1 == null ? "" : var1,
            var2,
            var3,
            var4,
            var5,
            var6,
            var7,
            var8,
            (float)var9.x,
            (float)var9.y,
            (float)var9.z,
            (float)var10.x,
            (float)var10.y,
            (float)var10.z
         ),
         new FabricPackets.Payload[0]
      );
   }

   static void sendWalkerStrike(
      String var0, String var1, int var2, int var3, float var4, float var5, float var6, float var7, boolean var8, double var9, double var11, double var13
   ) {
      FabricPackets.sendToServer(
         new LayoutPayloads.CrowdStrikeRequest(
            var0 == null ? "minecraft:overworld" : var0,
            var1 == null ? "" : var1,
            var2,
            var3,
            var4,
            var5,
            var6,
            var7,
            var8,
            (float)var9,
            (float)var11,
            (float)var13
         ),
         new FabricPackets.Payload[0]
      );
   }

   static void sendWalkerGunFx(String var0, String var1, int var2, Vec3 var3, Vec3 var4, BlockHitResult var5) {
      boolean var6 = var5 != null;
      BlockPos var7 = var6 ? var5.getBlockPos() : BlockPos.ZERO;
      byte var8 = var6 ? (byte)var5.getDirection().ordinal() : 0;
      FabricPackets.sendToServer(
         new LayoutPayloads.CrowdGunFxRequest(
            var0 == null ? "minecraft:overworld" : var0,
            var1 == null ? "" : var1,
            var2,
            (float)var3.x,
            (float)var3.y,
            (float)var3.z,
            (float)var4.x,
            (float)var4.y,
            (float)var4.z,
            var6,
            var7,
            var8
         ),
         new FabricPackets.Payload[0]
      );
   }

   static void resetServer() {
      EDITS.clear();
   }

   private static void receiveEdit(ServerPlayer var0, LayoutTransfer.Part var1) {
      long var2 = System.nanoTime();
      EDITS.values().removeIf(var2x -> var2x.expired(var2));
      if (var1.index() == 0) {
         if (!EDITS.containsKey(var0) && EDITS.size() >= 8) {
            return;
         }

         EDITS.put(var0, new LayoutTransfer.Assembly());
      }

      LayoutTransfer.Assembly var4 = EDITS.get(var0);
      if (var4 != null) {
         String var5 = var4.append(var1, var2, 4194304);
         if (var4.expired(var2)) {
            EDITS.remove(var0);
         }

         if (var5 != null) {
            ServerCrowdStore.handleClientEdit(var5, var0);
         }
      }
   }

   private static void encode(FriendlyByteBuf var0, LayoutTransfer.Part var1) {
      var0.writeVarInt(var1.index());
      var0.writeVarInt(var1.total());
      var0.writeByteArray(var1.bytes());
   }

   private static LayoutTransfer.Part decode(FriendlyByteBuf var0) {
      return new LayoutTransfer.Part(var0.readVarInt(), var0.readVarInt(), var0.readByteArray(24576));
   }

   static void sendRagdollCombatMode(boolean var0) {
      ClientOps.sendRagdollCombatMode(var0);
   }

   static final class ClientOps {
      static void sendRagdollCombatMode(boolean var0) {
         try {
            net.minecraft.client.Minecraft var1 = net.minecraft.client.Minecraft.getInstance();
            if (WorldSystem.serverComputeActive
               && var1 != null && var1.getConnection() != null
                              && FabricPackets.hasClientChannel(LayoutPayloads.RagdollCombatMode.TYPE)) {
               FabricPackets.sendToServer(new LayoutPayloads.RagdollCombatMode(var0));
            }
         } catch (Throwable ignored) {}
      }

      static boolean canSendHit(net.minecraft.client.Minecraft var0) {
         return WorldSystem.serverComputeActive && var0 != null && var0.getConnection() != null
            && FabricPackets.hasClientChannel(LayoutPayloads.CrowdHitRequest.TYPE);
      }

      static boolean canSendStrike(net.minecraft.client.Minecraft var0) {
         return WorldSystem.serverComputeActive && var0 != null && var0.getConnection() != null
            && FabricPackets.hasClientChannel(LayoutPayloads.CrowdStrikeRequest.TYPE);
      }

      static boolean canSendGunFx(net.minecraft.client.Minecraft var0) {
         return WorldSystem.serverComputeActive && var0 != null && var0.getConnection() != null
            && FabricPackets.hasClientChannel(LayoutPayloads.CrowdGunFxRequest.TYPE);
      }

      static void updateInfluence(net.minecraft.client.Minecraft var0, long var1) {
         if (WorldSystem.serverComputeActive && var0 != null && var0.getConnection() != null && var0.player != null
            && FabricPackets.hasClientChannel(LayoutPayloads.PlayerInfluence.TYPE)) {
            int var4 = WorldSystem.enabled && WorldSystem.activeEnabled && WorldSystem.avoidPlayers
               ? Compat1201.clamp((long)WorldSystem.playerRadius, -30, 30) : 0;
            if (var4 != LayoutPayloads.sentRadius
               || LayoutPayloads.sentPlayer != var0.player.getId()
               || var1 >= LayoutPayloads.nextRefresh
               || LayoutPayloads.nextRefresh - var1 > 100L) {
               FabricPackets.sendToServer(new LayoutPayloads.PlayerInfluence(var4));
               LayoutPayloads.sentRadius = var4;
               LayoutPayloads.sentPlayer = var0.player.getId();
               LayoutPayloads.nextRefresh = var1 + 100L;
            }
         } else {
            LayoutPayloads.sentRadius = Integer.MIN_VALUE;
         }
      }
   }

   record BehaviorEdit(boolean initial, String rules) implements FabricPackets.Payload {
      static final FabricPackets.Type<LayoutPayloads.BehaviorEdit> TYPE = new FabricPackets.Type<>(LayoutPayloads.BehaviorEdit.class, Compat1201.rl("bustling", "behavior_edit"));
      static final FabricPackets.Codec<FriendlyByteBuf, LayoutPayloads.BehaviorEdit> CODEC = FabricPackets.Codec.of(
         (var0, var1) -> { var0.writeBoolean(var1.initial); var0.writeUtf(var1.rules, 12000); },
         var0 -> new LayoutPayloads.BehaviorEdit(var0.readBoolean(), var0.readUtf(12000))
      );

      public FabricPackets.Type<LayoutPayloads.BehaviorEdit> type() {
         return TYPE;
      }
   }

   record BehaviorState(boolean unset, String rules) implements FabricPackets.Payload {
      static final FabricPackets.Type<LayoutPayloads.BehaviorState> TYPE = new FabricPackets.Type<>(LayoutPayloads.BehaviorState.class, Compat1201.rl("bustling", "behavior_state"));
      static final FabricPackets.Codec<FriendlyByteBuf, LayoutPayloads.BehaviorState> CODEC = FabricPackets.Codec.of(
         (var0, var1) -> { var0.writeBoolean(var1.unset); var0.writeUtf(var1.rules, 12000); },
         var0 -> new LayoutPayloads.BehaviorState(var0.readBoolean(), var0.readUtf(12000))
      );

      public FabricPackets.Type<LayoutPayloads.BehaviorState> type() {
         return TYPE;
      }
   }

   private static final class ClientSync {
      private static final Map<String, Integer> LAST_COUNT = new HashMap<>();
      private static final Map<String, Long> LAST_LOG_MS = new HashMap<>();

      static void onRagdollState(LayoutPayloads.RagdollState var0) {
         WorldSystem.applyRagdollState(var0.enabled(), var0.mayManage());
         if (LayoutPayloads.DEBUG_SYNC) {
            System.out.println("[Bustling-Debug] Client recv RagdollState enabled=" + WorldSystem.ragdollCombat);
         }
      }

      static void onComputeState(boolean var0) {
         WorldClient.refreshWorldMode();
         if (!WorldSystem.localWorld) {
            net.minecraft.client.Minecraft var1 = net.minecraft.client.Minecraft.getInstance();
            net.minecraft.client.multiplayer.ClientPacketListener var2 = var1.getConnection();
            boolean var3 = ServerCrowdCompute.isReplayServer(var1.getSingleplayerServer());
            var0 = var0 && (var3 || var2 != null);
            if (var2 != null) FabricPackets.Client.noteCompute(var2);
            WorldSystem.serverComputeActive = var0;
            ClientBehavior.remote = null;
            if (!var0) {
               WorldSystem.applyRagdollState(false, false);
               CrowdNavigation.clearServerSnapshots();
            }

            WorldSystem.invalidate();
            if (!var3) {
               ToolHud.notify(Texts.tr(var0 ? "server_compute.enabled" : "server_compute.disabled"));
            }

            if (LayoutPayloads.DEBUG_SYNC) {
               System.out.println("[Bustling-Debug] Client recv ServerComputeState enabled=" + var0);
            }
         }
      }

      static void onComputeSync(LayoutPayloads.CrowdComputeSync var0) {
         if (WorldSystem.serverComputeActive) {
            ArrayList var1 = new ArrayList(var0.actors().size());

            for (LayoutPayloads.SyncActor var3 : var0.actors()) {
               var1.add(
                  new CrowdNavigation.SyncedActor(
                     var3.index(), var3.x(), var3.y(), var3.z(), var3.yaw(), var3.speed(), var3.hurt(), var3.aggro(), var3.aggroTarget(), var3.panic()
                  )
               );
            }

            ArrayList var11 = new ArrayList(var0.deaths().size());

            for (LayoutPayloads.SyncDeath var4 : var0.deaths()) {
               var11.add(new CrowdNavigation.SyncedDeathSite(var4.index(), var4.x(), var4.y(), var4.z()));
            }

            CrowdNavigation.applyServerSnapshot(var0.dim(), var0.emitterId(), var0.totalCount(), var0.worldDay(), var0.full(), var1, var11);
            if (var0.full() && WorldSystem.ragdollCombat) {
               CrowdRagdolls.applyServerDeaths(var0.dim(), var0.emitterId(), var0.worldDay(), var11);
            }

            if (LayoutPayloads.DEBUG_SYNC) {
               long var13 = System.currentTimeMillis();
               Integer var5 = LAST_COUNT.get(var0.emitterId());
               long var6 = LAST_LOG_MS.getOrDefault(var0.emitterId(), 0L);
               if (var5 == null || var5 != var0.totalCount() || var0.totalCount() == 0 || var13 - var6 >= 2500L) {
                  LAST_COUNT.put(var0.emitterId(), var0.totalCount());
                  LAST_LOG_MS.put(var0.emitterId(), var13);
                  int var8 = 0;

                  for (CrowdNavigation.SyncedActor var10 : (List<CrowdNavigation.SyncedActor>)var1) {
                     if (var10.speed() > 0.05F) {
                        var8++;
                     }
                  }

                  String var14 = var1.isEmpty()
                     ? "none"
                     : String.format(
                        Locale.ROOT,
                        "idx=%d pos=(%.2f,%.2f,%.2f) yaw=%.1f spd=%.2f aggro=%s tgt=%d",
                        ((CrowdNavigation.SyncedActor)var1.get(0)).index(),
                        ((CrowdNavigation.SyncedActor)var1.get(0)).x(),
                        ((CrowdNavigation.SyncedActor)var1.get(0)).y(),
                        ((CrowdNavigation.SyncedActor)var1.get(0)).z(),
                        ((CrowdNavigation.SyncedActor)var1.get(0)).yaw(),
                        ((CrowdNavigation.SyncedActor)var1.get(0)).speed(),
                        ((CrowdNavigation.SyncedActor)var1.get(0)).aggro(),
                        ((CrowdNavigation.SyncedActor)var1.get(0)).aggroTarget()
                     );
                  System.out
                     .println(
                        "[Bustling-Debug] Client recv CrowdComputeSync id="
                           + var0.emitterId()
                           + " total="
                           + var0.totalCount()
                           + " actors="
                           + var1.size()
                           + " moving="
                           + var8
                           + " deaths="
                           + var11.size()
                           + " planned="
                           + WorldSystem.totalPlanned()
                           + " sample=["
                           + var14
                           + "]"
                     );
                  Bustling.LOGGER
                     .info(
                        "[Bustling-Debug] Client recv CrowdComputeSync id={} total={} actors={} moving={} deaths={} planned={} sample=[{}]",
                        new Object[]{var0.emitterId(), var0.totalCount(), var1.size(), var8, var11.size(), WorldSystem.totalPlanned(), var14}
                     );
               }
            }
         }
      }

      static void onHitBroadcast(LayoutPayloads.CrowdHitBroadcast var0) {
         if (LayoutPayloads.DEBUG_SYNC) {
            System.out
               .println(
                  "[Bustling-Debug] Client recv CrowdHitBroadcast id="
                     + var0.emitterId()
                     + " idx="
                     + var0.actorIndex()
                     + " attacker="
                     + var0.attackerEntityId()
                     + " hp="
                     + var0.newHp()
                     + " fatal="
                     + var0.fatal()
               );
         }

         if (WorldSystem.serverComputeActive && WorldSystem.ragdollCombat) {
            CrowdRagdolls.applySyncedHit(var0);
         }
      }

      static void onGunFxBroadcast(LayoutPayloads.CrowdGunFxBroadcast var0) {
         if (LayoutPayloads.DEBUG_SYNC) {
            System.out.println("[Bustling-Debug] Client recv CrowdGunFxBroadcast id=" + var0.emitterId() + " idx=" + var0.actorIndex());
         }

         if (WorldSystem.serverComputeActive && WorldSystem.ragdollCombat) {
            CrowdRagdolls.applySyncedGunFx(var0);
         }
      }
   }

   record CrowdComputeSync(
      String dim, String emitterId, int totalCount, long worldDay, boolean full, List<LayoutPayloads.SyncActor> actors, List<LayoutPayloads.SyncDeath> deaths
   ) implements FabricPackets.Payload {
      static final FabricPackets.Type<LayoutPayloads.CrowdComputeSync> TYPE = new FabricPackets.Type<>(LayoutPayloads.CrowdComputeSync.class, Compat1201.rl("bustling", "crowd_compute_sync_v2"));
      static final FabricPackets.Codec<FriendlyByteBuf, LayoutPayloads.CrowdComputeSync> CODEC = FabricPackets.Codec.of(CrowdSyncCodec::write, CrowdSyncCodec::read);

      public FabricPackets.Type<LayoutPayloads.CrowdComputeSync> type() {
         return TYPE;
      }
   }

   record CrowdGunFxBroadcast(
      String dim,
      String emitterId,
      int actorIndex,
      float muzzleX,
      float muzzleY,
      float muzzleZ,
      float endX,
      float endY,
      float endZ,
      boolean hasBlockHit,
      BlockPos blockPos,
      byte hitFaceOrdinal
   ) implements FabricPackets.Payload {
      static final FabricPackets.Type<LayoutPayloads.CrowdGunFxBroadcast> TYPE = new FabricPackets.Type<>(LayoutPayloads.CrowdGunFxBroadcast.class, Compat1201.rl("bustling", "crowd_gunfx_bcast"));
      static final FabricPackets.Codec<FriendlyByteBuf, LayoutPayloads.CrowdGunFxBroadcast> CODEC = FabricPackets.Codec.of(
         (var0, var1) -> {
            var0.writeUtf(var1.dim, 128);
            var0.writeUtf(var1.emitterId, 160);
            var0.writeVarInt(var1.actorIndex);
            var0.writeFloat(var1.muzzleX);
            var0.writeFloat(var1.muzzleY);
            var0.writeFloat(var1.muzzleZ);
            var0.writeFloat(var1.endX);
            var0.writeFloat(var1.endY);
            var0.writeFloat(var1.endZ);
            var0.writeBoolean(var1.hasBlockHit);
            var0.writeBlockPos(var1.blockPos);
            var0.writeByte(var1.hitFaceOrdinal);
         },
         var0 -> new LayoutPayloads.CrowdGunFxBroadcast(
            var0.readUtf(128),
            var0.readUtf(160),
            var0.readVarInt(),
            var0.readFloat(),
            var0.readFloat(),
            var0.readFloat(),
            var0.readFloat(),
            var0.readFloat(),
            var0.readFloat(),
            var0.readBoolean(),
            var0.readBlockPos(),
            var0.readByte()
         )
      );

      public FabricPackets.Type<LayoutPayloads.CrowdGunFxBroadcast> type() {
         return TYPE;
      }
   }

   record CrowdGunFxRequest(
      String dim,
      String emitterId,
      int actorIndex,
      float muzzleX,
      float muzzleY,
      float muzzleZ,
      float endX,
      float endY,
      float endZ,
      boolean hasBlockHit,
      BlockPos blockPos,
      byte hitFaceOrdinal
   ) implements FabricPackets.Payload {
      static final FabricPackets.Type<LayoutPayloads.CrowdGunFxRequest> TYPE = new FabricPackets.Type<>(LayoutPayloads.CrowdGunFxRequest.class, Compat1201.rl("bustling", "crowd_gunfx_req"));
      static final FabricPackets.Codec<FriendlyByteBuf, LayoutPayloads.CrowdGunFxRequest> CODEC = FabricPackets.Codec.of(
         (var0, var1) -> {
            var0.writeUtf(var1.dim, 128);
            var0.writeUtf(var1.emitterId, 160);
            var0.writeVarInt(var1.actorIndex);
            var0.writeFloat(var1.muzzleX);
            var0.writeFloat(var1.muzzleY);
            var0.writeFloat(var1.muzzleZ);
            var0.writeFloat(var1.endX);
            var0.writeFloat(var1.endY);
            var0.writeFloat(var1.endZ);
            var0.writeBoolean(var1.hasBlockHit);
            var0.writeBlockPos(var1.blockPos);
            var0.writeByte(var1.hitFaceOrdinal);
         },
         var0 -> new LayoutPayloads.CrowdGunFxRequest(
            var0.readUtf(128),
            var0.readUtf(160),
            var0.readVarInt(),
            var0.readFloat(),
            var0.readFloat(),
            var0.readFloat(),
            var0.readFloat(),
            var0.readFloat(),
            var0.readFloat(),
            var0.readBoolean(),
            var0.readBlockPos(),
            var0.readByte()
         )
      );

      public FabricPackets.Type<LayoutPayloads.CrowdGunFxRequest> type() {
         return TYPE;
      }
   }

   record CrowdHitBroadcast(
      String dim,
      String emitterId,
      int actorIndex,
      int attackerEntityId,
      int partOrdinal,
      float damage,
      float kbFactor,
      float newHp,
      boolean fatal,
      boolean groupAggro,
      boolean allowDismember,
      boolean explosive,
      byte bloodKind,
      float hitX,
      float hitY,
      float hitZ,
      float srcX,
      float srcY,
      float srcZ,
      float dirX,
      float dirY,
      float dirZ
   ) implements FabricPackets.Payload {
      static final FabricPackets.Type<LayoutPayloads.CrowdHitBroadcast> TYPE = new FabricPackets.Type<>(LayoutPayloads.CrowdHitBroadcast.class, Compat1201.rl("bustling", "crowd_hit_bcast"));
      static final FabricPackets.Codec<FriendlyByteBuf, LayoutPayloads.CrowdHitBroadcast> CODEC = FabricPackets.Codec.of(
         (var0, var1) -> {
            var0.writeUtf(var1.dim, 128);
            var0.writeUtf(var1.emitterId, 160);
            var0.writeVarInt(var1.actorIndex);
            var0.writeVarInt(var1.attackerEntityId);
            var0.writeVarInt(var1.partOrdinal);
            var0.writeFloat(var1.damage);
            var0.writeFloat(var1.kbFactor);
            var0.writeFloat(var1.newHp);
            int var2 = (var1.fatal ? 1 : 0) | (var1.groupAggro ? 2 : 0) | (var1.allowDismember ? 4 : 0) | (var1.explosive ? 8 : 0);
            var0.writeByte(var2);
            var0.writeByte(var1.bloodKind);
            var0.writeFloat(var1.hitX);
            var0.writeFloat(var1.hitY);
            var0.writeFloat(var1.hitZ);
            var0.writeFloat(var1.srcX);
            var0.writeFloat(var1.srcY);
            var0.writeFloat(var1.srcZ);
            var0.writeFloat(var1.dirX);
            var0.writeFloat(var1.dirY);
            var0.writeFloat(var1.dirZ);
         },
         var0 -> {
            String var1 = var0.readUtf(128);
            String var2 = var0.readUtf(160);
            int var3 = var0.readVarInt();
            int var4 = var0.readVarInt();
            int var5 = var0.readVarInt();
            float var6 = var0.readFloat();
            float var7 = var0.readFloat();
            float var8 = var0.readFloat();
            byte var9 = var0.readByte();
            byte var10 = var0.readByte();
            return new LayoutPayloads.CrowdHitBroadcast(
               var1,
               var2,
               var3,
               var4,
               var5,
               var6,
               var7,
               var8,
               (var9 & 1) != 0,
               (var9 & 2) != 0,
               (var9 & 4) != 0,
               (var9 & 8) != 0,
               var10,
               var0.readFloat(),
               var0.readFloat(),
               var0.readFloat(),
               var0.readFloat(),
               var0.readFloat(),
               var0.readFloat(),
               var0.readFloat(),
               var0.readFloat(),
               var0.readFloat()
            );
         }
      );

      public FabricPackets.Type<LayoutPayloads.CrowdHitBroadcast> type() {
         return TYPE;
      }
   }

   record CrowdHitRequest(
      String dim,
      String emitterId,
      int actorIndex,
      int partOrdinal,
      float damage,
      float kbFactor,
      boolean allowDismember,
      boolean explosive,
      byte bloodKind,
      float srcX,
      float srcY,
      float srcZ,
      float dirX,
      float dirY,
      float dirZ
   ) implements FabricPackets.Payload {
      static final FabricPackets.Type<LayoutPayloads.CrowdHitRequest> TYPE = new FabricPackets.Type<>(LayoutPayloads.CrowdHitRequest.class, Compat1201.rl("bustling", "crowd_hit_req"));
      static final FabricPackets.Codec<FriendlyByteBuf, LayoutPayloads.CrowdHitRequest> CODEC = FabricPackets.Codec.of(
         (var0, var1) -> {
            var0.writeUtf(var1.dim, 128);
            var0.writeUtf(var1.emitterId, 160);
            var0.writeVarInt(var1.actorIndex);
            var0.writeVarInt(var1.partOrdinal);
            var0.writeFloat(var1.damage);
            var0.writeFloat(var1.kbFactor);
            int var2 = (var1.allowDismember ? 1 : 0) | (var1.explosive ? 2 : 0);
            var0.writeByte(var2);
            var0.writeByte(var1.bloodKind);
            var0.writeFloat(var1.srcX);
            var0.writeFloat(var1.srcY);
            var0.writeFloat(var1.srcZ);
            var0.writeFloat(var1.dirX);
            var0.writeFloat(var1.dirY);
            var0.writeFloat(var1.dirZ);
         },
         var0 -> {
            String var1 = var0.readUtf(128);
            String var2 = var0.readUtf(160);
            int var3 = var0.readVarInt();
            int var4 = var0.readVarInt();
            float var5 = var0.readFloat();
            float var6 = var0.readFloat();
            byte var7 = var0.readByte();
            byte var8 = var0.readByte();
            return new LayoutPayloads.CrowdHitRequest(
               var1,
               var2,
               var3,
               var4,
               var5,
               var6,
               (var7 & 1) != 0,
               (var7 & 2) != 0,
               var8,
               var0.readFloat(),
               var0.readFloat(),
               var0.readFloat(),
               var0.readFloat(),
               var0.readFloat(),
               var0.readFloat()
            );
         }
      );

      public FabricPackets.Type<LayoutPayloads.CrowdHitRequest> type() {
         return TYPE;
      }
   }

   record CrowdStrikeRequest(
      String dim,
      String emitterId,
      int actorIndex,
      int targetEntityId,
      float damage,
      float kbX,
      float kbY,
      float kbZ,
      boolean isGun,
      float muzzleX,
      float muzzleY,
      float muzzleZ
   ) implements FabricPackets.Payload {
      static final FabricPackets.Type<LayoutPayloads.CrowdStrikeRequest> TYPE = new FabricPackets.Type<>(LayoutPayloads.CrowdStrikeRequest.class, Compat1201.rl("bustling", "crowd_strike_req"));
      static final FabricPackets.Codec<FriendlyByteBuf, LayoutPayloads.CrowdStrikeRequest> CODEC = FabricPackets.Codec.of(
         (var0, var1) -> {
            var0.writeUtf(var1.dim, 128);
            var0.writeUtf(var1.emitterId, 160);
            var0.writeVarInt(var1.actorIndex);
            var0.writeVarInt(var1.targetEntityId);
            var0.writeFloat(var1.damage);
            var0.writeFloat(var1.kbX);
            var0.writeFloat(var1.kbY);
            var0.writeFloat(var1.kbZ);
            var0.writeBoolean(var1.isGun);
            var0.writeFloat(var1.muzzleX);
            var0.writeFloat(var1.muzzleY);
            var0.writeFloat(var1.muzzleZ);
         },
         var0 -> new LayoutPayloads.CrowdStrikeRequest(
            var0.readUtf(128),
            var0.readUtf(160),
            var0.readVarInt(),
            var0.readVarInt(),
            var0.readFloat(),
            var0.readFloat(),
            var0.readFloat(),
            var0.readFloat(),
            var0.readBoolean(),
            var0.readFloat(),
            var0.readFloat(),
            var0.readFloat()
         )
      );

      public FabricPackets.Type<LayoutPayloads.CrowdStrikeRequest> type() {
         return TYPE;
      }
   }

   record DoorToggle(BlockPos pos, boolean open) implements FabricPackets.Payload {
      static final FabricPackets.Type<LayoutPayloads.DoorToggle> TYPE = new FabricPackets.Type<>(LayoutPayloads.DoorToggle.class, Compat1201.rl("bustling", "door_toggle"));
      static final FabricPackets.Codec<FriendlyByteBuf, LayoutPayloads.DoorToggle> CODEC = FabricPackets.Codec.of((var0, var1) -> {
         var0.writeBlockPos(var1.pos);
         var0.writeBoolean(var1.open);
      }, var0 -> new LayoutPayloads.DoorToggle(var0.readBlockPos(), var0.readBoolean()));

      public FabricPackets.Type<LayoutPayloads.DoorToggle> type() {
         return TYPE;
      }
   }

   record Edit(LayoutTransfer.Part part) implements FabricPackets.Payload {
      static final FabricPackets.Type<LayoutPayloads.Edit> TYPE = new FabricPackets.Type<>(LayoutPayloads.Edit.class, Compat1201.rl("bustling", "layout_edit"));
      static final FabricPackets.Codec<FriendlyByteBuf, LayoutPayloads.Edit> CODEC = FabricPackets.Codec.of(
         (var0, var1) -> LayoutPayloads.encode(var0, var1.part), var0 -> new LayoutPayloads.Edit(LayoutPayloads.decode(var0))
      );

      public FabricPackets.Type<LayoutPayloads.Edit> type() {
         return TYPE;
      }
   }

   record PlayerInfluence(int radius) implements FabricPackets.Payload {
      static final FabricPackets.Type<LayoutPayloads.PlayerInfluence> TYPE = new FabricPackets.Type<>(LayoutPayloads.PlayerInfluence.class, Compat1201.rl("bustling", "player_influence"));
      static final FabricPackets.Codec<FriendlyByteBuf, LayoutPayloads.PlayerInfluence> CODEC = FabricPackets.Codec.of(
         (var0, var1) -> var0.writeByte(var1.radius), var0 -> new LayoutPayloads.PlayerInfluence(var0.readByte())
      );

      public FabricPackets.Type<LayoutPayloads.PlayerInfluence> type() {
         return TYPE;
      }
   }

   record RagdollCombatMode(boolean enabled) implements FabricPackets.Payload {
      static final FabricPackets.Type<LayoutPayloads.RagdollCombatMode> TYPE = new FabricPackets.Type<>(LayoutPayloads.RagdollCombatMode.class, Compat1201.rl("bustling", "ragdoll_mode"));
      static final FabricPackets.Codec<FriendlyByteBuf, LayoutPayloads.RagdollCombatMode> CODEC = FabricPackets.Codec.of(
         (var0, var1) -> var0.writeBoolean(var1.enabled), var0 -> new LayoutPayloads.RagdollCombatMode(var0.readBoolean())
      );

      public FabricPackets.Type<LayoutPayloads.RagdollCombatMode> type() {
         return TYPE;
      }
   }

   record RagdollState(boolean enabled, boolean mayManage) implements FabricPackets.Payload {
      static final FabricPackets.Type<LayoutPayloads.RagdollState> TYPE = new FabricPackets.Type<>(LayoutPayloads.RagdollState.class, Compat1201.rl("bustling", "ragdoll_state"));
      static final FabricPackets.Codec<FriendlyByteBuf, LayoutPayloads.RagdollState> CODEC = FabricPackets.Codec.of((var0, var1) -> {
         var0.writeBoolean(var1.enabled());
         var0.writeBoolean(var1.mayManage());
      }, var0 -> new LayoutPayloads.RagdollState(var0.readBoolean(), var0.readBoolean()));

      public FabricPackets.Type<LayoutPayloads.RagdollState> type() {
         return TYPE;
      }
   }

   record ServerComputeState(boolean enabled) implements FabricPackets.Payload {
      static final FabricPackets.Type<LayoutPayloads.ServerComputeState> TYPE = new FabricPackets.Type<>(LayoutPayloads.ServerComputeState.class, Compat1201.rl("bustling", "server_compute_state"));
      static final FabricPackets.Codec<FriendlyByteBuf, LayoutPayloads.ServerComputeState> CODEC = FabricPackets.Codec.of(
         (var0, var1) -> var0.writeBoolean(var1.enabled), var0 -> new LayoutPayloads.ServerComputeState(var0.readBoolean())
      );

      public FabricPackets.Type<LayoutPayloads.ServerComputeState> type() {
         return TYPE;
      }
   }

   public record Sync(LayoutTransfer.Part part) implements FabricPackets.Payload {
      static final FabricPackets.Type<LayoutPayloads.Sync> TYPE = new FabricPackets.Type<>(LayoutPayloads.Sync.class, Compat1201.rl("bustling", "layout_sync"));
      static final FabricPackets.Codec<FriendlyByteBuf, LayoutPayloads.Sync> CODEC = FabricPackets.Codec.of(
         (var0, var1) -> LayoutPayloads.encode(var0, var1.part), var0 -> new LayoutPayloads.Sync(LayoutPayloads.decode(var0))
      );

      public FabricPackets.Type<LayoutPayloads.Sync> type() {
         return TYPE;
      }

      public int remainingBatches() {
         return Math.max(0, this.part.total() - 1 - this.part.index());
      }
   }

   record SyncActor(int index, double x, double y, double z, float yaw, float speed, boolean hurt, boolean aggro, int aggroTarget, boolean panic) {
      SyncActor(int var1, double var2, double var4, double var6, float var8, float var9, boolean var10, boolean var11, int var12) {
         this(var1, var2, var4, var6, var8, var9, var10, var11, var12, false);
      }
   }

   record SyncDeath(int index, double x, double y, double z) {
   }
}
