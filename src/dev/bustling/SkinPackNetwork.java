package dev.bustling;

import io.netty.handler.codec.DecoderException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class SkinPackNetwork {
   static final int SKINS_PER_PART = 16;
   static final int MAX_PARTS = 32;
   private static final AtomicInteger TRANSFER_IDS = new AtomicInteger(1);
   static volatile java.util.function.Consumer<PartPacket> clientReceiver=packet->{};
   private static volatile List<SkinPackNetwork.PreparedPack> serverPacks = List.of();

   private SkinPackNetwork() {
   }

   public static void init(IEventBus var0) {
      var0.addListener(SkinPackNetwork::register);
      NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, YsmModelImports::prepare);
      NeoForge.EVENT_BUS.addListener(SkinPackNetwork::load);
      NeoForge.EVENT_BUS.addListener(SkinPackNetwork::tick);
      NeoForge.EVENT_BUS.addListener(SkinPackNetwork::clear);
      OpenWeapons.init(var0);
      OpenWeaponCombat.init(var0);
      if (FMLEnvironment.dist.isClient()) {
         ClientOpenBootstrap.init(var0);
      }
   }

   private static final java.util.Map<java.util.UUID,java.util.ArrayDeque<PartPacket>> sends=new java.util.LinkedHashMap<>();
   private static final java.util.Set<java.util.UUID> waiting=new java.util.LinkedHashSet<>();
   private static int generation;
   private static boolean ready,loading;
   private static void load(ServerStartedEvent e){
      var server=e.getServer();
      if(server.isDedicatedServer()&&!ServerCrowdCompute.isReplayServer(server))prepareAsync(server);
   }
   static void refreshLan(net.minecraft.server.MinecraftServer server) {
      server.execute(()->{if(server.isPublished()&&!server.isDedicatedServer()&&!ServerCrowdCompute.isReplayServer(server))prepareAsync(server);});
   }
   private static void prepareAsync(net.minecraft.server.MinecraftServer server){
      int id=++generation;loading=true;
      java.util.concurrent.CompletableFuture.supplyAsync(()->SkinPackFiles.load().stream().map(SkinPackNetwork::prepare).toList(),
         net.minecraft.Util.backgroundExecutor()).whenCompleteAsync((packs,ex)->{
         if(id!=generation)return;
         loading=false;ready=true;
         if(ex==null)serverPacks=packs;else Bustling.LOGGER.warn("Skin catalog load failed",ex);
         for(var who:waiting){var p=server.getPlayerList().getPlayer(who);if(p!=null)sendTo(p);}
         waiting.clear();
      },server);
   }
   private static void tick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event){
      var server=event.getServer();
      if(!ready&&!loading&&server.isPublished()&&!server.isDedicatedServer()&&!ServerCrowdCompute.isReplayServer(server))prepareAsync(server);
      int n=4;
      for(var it=sends.entrySet().iterator();it.hasNext()&&n>0;){
         var e=it.next();var p=server.getPlayerList().getPlayer(e.getKey());
         if(p==null||p.connection==null||!p.connection.hasChannel(PartPacket.TYPE)){it.remove();continue;}
         while(!e.getValue().isEmpty()&&n>0){PacketDistributor.sendToPlayer(p,e.getValue().removeFirst());n--;}
         if(e.getValue().isEmpty())it.remove();
      }
   }
   private static void clear(ServerStoppedEvent e) {
      generation++;loading=ready=false;sends.clear();waiting.clear();serverPacks=List.of();
   }

   static List<SkinPackNetwork.PartPacket> splitForTest(SkinPackFiles.Pack var0) {
      SkinPackNetwork.PreparedPack var1 = prepare(var0);
      int var2 = TRANSFER_IDS.getAndIncrement();
      int var3 = var1.parts().size();
      ArrayList var4 = new ArrayList(var3);

      for (int var5 = 0; var5 < var3; var5++) {
         var4.add(
            new SkinPackNetwork.PartPacket(
               var2, var1.id(), var5 == 0 ? var1.name() : "", var5 == 0 ? var1.description() : "", var1.totalSkins(), var5, var3, var1.parts().get(var5)
            )
         );
      }

      return var4;
   }

   private static SkinPackNetwork.PreparedPack prepare(SkinPackFiles.Pack var0) {
      List var1 = var0.skins();
      ArrayList var2 = new ArrayList();

      for (int var3 = 0; var3 < var1.size(); var3 += 16) {
         int var4 = Math.min(var1.size(), var3 + 16);
         ArrayList var5 = new ArrayList(var4 - var3);

         for (int var6 = var3; var6 < var4; var6++) {
            SkinPackFiles.Skin var7 = (SkinPackFiles.Skin)var1.get(var6);
            var5.add(new SkinPackNetwork.EncodedSkin(var7.slim(), var7.weight(), SkinPackFiles.compressPixels(var7.pixels())));
         }

         var2.add(List.copyOf(var5));
      }

      return new SkinPackNetwork.PreparedPack(var0.id(), var0.name(), var0.description(), var1.size(), List.copyOf(var2));
   }

   private static void register(RegisterPayloadHandlersEvent var0) {
      var0.registrar("2")
         .optional()
         .playToClient(
            SkinPackNetwork.PartPacket.TYPE, SkinPackNetwork.PartPacket.CODEC, (var0x, var1) -> var1.enqueueWork(() -> clientReceiver.accept(var0x))
         );
   }

   static void sendTo(ServerPlayer p) {
      var server=p.getServer();
      if(server==null||ServerCrowdCompute.isReplayServer(server)||p.connection==null||
          p.connection.getConnection().isMemoryConnection()||server.isSingleplayerOwner(p.getGameProfile())||!p.connection.hasChannel(PartPacket.TYPE))return;
      if(!ready||loading){waiting.add(p.getUUID());if(!loading)prepareAsync(server);return;}
      var queue=new java.util.ArrayDeque<PartPacket>();
      for(var pack:serverPacks){
         int id=TRANSFER_IDS.getAndIncrement(),n=pack.parts().size();
         for(int i=0;i<n;i++)queue.add(new PartPacket(id,pack.id(),i==0?pack.name():"",i==0?pack.description():"",pack.totalSkins(),i,n,pack.parts().get(i)));
      }
      if(!queue.isEmpty())sends.put(p.getUUID(),queue);
   }

   record EncodedSkin(boolean slim, int weight, byte[] compressed) {
   }

   record PartPacket(
      int transferId, String id, String name, String description, int totalSkins, int partIndex, int partCount, List<SkinPackNetwork.EncodedSkin> skins
   ) implements CustomPacketPayload {
      static final Type<SkinPackNetwork.PartPacket> TYPE = new Type(ResourceLocation.fromNamespaceAndPath("bustling", "skin_pack_part"));
      static final StreamCodec<FriendlyByteBuf, SkinPackNetwork.PartPacket> CODEC = StreamCodec.of(
         SkinPackNetwork.PartPacket::encode, SkinPackNetwork.PartPacket::decode
      );

      private static void encode(FriendlyByteBuf var0, SkinPackNetwork.PartPacket var1) {
         var0.writeVarInt(var1.transferId());
         var0.writeUtf(var1.id(), 48);
         var0.writeVarInt(var1.totalSkins());
         var0.writeVarInt(var1.partIndex());
         var0.writeVarInt(var1.partCount());
         if (var1.partIndex() == 0) {
            var0.writeUtf(var1.name(), 64);
            var0.writeUtf(var1.description(), 240);
         }

         var0.writeVarInt(var1.skins().size());

         for (SkinPackNetwork.EncodedSkin var3 : var1.skins()) {
            var0.writeBoolean(var3.slim());
            var0.writeVarInt(var3.weight());
            var0.writeByteArray(var3.compressed());
         }
      }

      private static SkinPackNetwork.PartPacket decode(FriendlyByteBuf var0) {
         int var1 = var0.readVarInt();
         String var2 = var0.readUtf(48);
         int var3 = var0.readVarInt();
         int var4 = var0.readVarInt();
         int var5 = var0.readVarInt();
         if (SkinPackFiles.ID.matcher(var2).matches() && var3 >= 1 && var3 <= 512 && var5 >= 1 && var5 <= 32 && var4 >= 0 && var4 < var5) {
            String var6 = "";
            String var7 = "";
            if (var4 == 0) {
               var6 = var0.readUtf(64);
               var7 = var0.readUtf(240);
               if (!SkinPackFiles.validName(var6) || !SkinPackFiles.validDescription(var7)) {
                  throw new DecoderException("Invalid Bustling skin pack metadata");
               }
            }

            int var8 = var0.readVarInt();
            if (var8 >= 1 && var8 <= 16) {
               ArrayList var9 = new ArrayList(var8);

               for (int var10 = 0; var10 < var8; var10++) {
                  boolean var11 = var0.readBoolean();
                  int var12 = var0.readVarInt();
                  if (var12 < 1 || var12 > 10000) {
                     throw new DecoderException("Invalid skin weight");
                  }

                  byte[] var13 = var0.readByteArray(32768);
                  if (var13.length == 0) {
                     throw new DecoderException("Empty compressed skin");
                  }

                  var9.add(new SkinPackNetwork.EncodedSkin(var11, var12, var13));
               }

               return new SkinPackNetwork.PartPacket(var1, var2, var6, var7, var3, var4, var5, List.copyOf(var9));
            } else {
               throw new DecoderException("Invalid Bustling skin pack chunk size");
            }
         } else {
            throw new DecoderException("Invalid Bustling skin pack chunk header");
         }
      }

      List<SkinPackFiles.Skin> decodeSkins() throws IOException {
         ArrayList var1 = new ArrayList(this.skins.size());

         for (SkinPackNetwork.EncodedSkin var3 : this.skins) {
            var1.add(new SkinPackFiles.Skin(var3.slim(), var3.weight(), SkinPackFiles.decompressPixels(var3.compressed())));
         }

         return var1;
      }

      public Type<SkinPackNetwork.PartPacket> type() {
         return TYPE;
      }
   }

   private record PreparedPack(String id, String name, String description, int totalSkins, List<List<SkinPackNetwork.EncodedSkin>> parts) {
   }
}
