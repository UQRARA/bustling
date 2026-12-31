package dev.bustling;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.bustling.CrowdData.Emitter;
import dev.bustling.CrowdData.Emitter.MobWeight;
import dev.bustling.SkinLibrary.Skin;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.Map.Entry;
import java.util.concurrent.CompletableFuture;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.ClientTickEvent.Post;
import net.neoforged.neoforge.common.NeoForge;

public final class ClientSkinPacks {
   static final int ATLAS_TILES = 32;
   static final int ATLAS_CAPACITY = 1024;
   static final int ATLAS_SIZE = 2048;
   static final float CELL_UV = 0.03125F;
   private static final int UPLOADS_PER_TICK = 32;
   private static final int MAX_RAGDOLL_TEXTURES = 32;
   private static final int MAX_NATIVE_TEXTURES = 96;
   private static final Map<String, ClientSkinPacks.LoadedPack> LOCAL = new LinkedHashMap<>();
   private static final Map<String, ClientSkinPacks.LoadedPack> SERVER = new LinkedHashMap<>();
   private static final Map<String, ClientSkinPacks.LoadedPack> EXAMPLES = new LinkedHashMap<>();
   private static final Map<String, ClientSkinPacks.PendingTransfer> PENDING_TRANSFERS = new HashMap<>();
   private static final Map<String, ClientSkinPacks.AtlasSlot> SLOT_BY_NAME = new HashMap<>();
   private static final List<ClientSkinPacks.AtlasPage> ATLAS_PAGES = new ArrayList<>();
   private static final ArrayDeque<ClientSkinPacks.AtlasSlot> UPLOAD_QUEUE = new ArrayDeque<>();
   private static final LinkedHashMap<String, ResourceLocation> STANDALONE_CACHE = new LinkedHashMap<>(32, 0.75F, true);
   private static final LinkedHashMap<String, Integer> NATIVE_CACHE = new LinkedHashMap<>(MAX_NATIVE_TEXTURES, 0.75F, true);
   private static boolean tickHooked;
   private static boolean loading;
   private static int revision;
   private static int remoteSkinCount;
   private static final ResourceLocation[] ragSlots = new ResourceLocation[MAX_RAGDOLL_TEXTURES];
   private static final ResourceLocation[] nativeSlots = new ResourceLocation[MAX_NATIVE_TEXTURES];
   private static int nativeTexSeq;
   private static final Set<ResourceLocation> activeRagTextures = new java.util.HashSet<>();
   private record Deferred(PendingTransfer target, Runnable enqueue) {}
   private static final ArrayDeque<Deferred> waiting = new ArrayDeque<>();
   private static PlayerModel<?> previewWide;
   private static PlayerModel<?> previewSlim;
   private static int nextAtlasPageId;
   private static boolean pendingReload;
   private static final int PITCH=66, PER_LINE=31, CAPACITY=PER_LINE*PER_LINE;
   private static final java.util.Map<String,Long> rejected=new LinkedHashMap<>();
   private static final java.util.concurrent.Semaphore decodeBudget=new java.util.concurrent.Semaphore(144);
   private static int instantBudget=4;
   private static int totalPendingSkins(){
      int n=0; for(PendingTransfer p:PENDING_TRANSFERS.values())n+=p.totalSkins; return n;
   }
   private static String key(String id,int tx){return id+"#"+tx;}
   private static void reject(String id,int tx){
      PendingTransfer p=PENDING_TRANSFERS.get(id);
      if(p!=null&&p.transferId==tx){PENDING_TRANSFERS.remove(id);waiting.removeIf(j->j.target()==p);}
      if(rejected.size()>=192)rejected.remove(rejected.keySet().iterator().next());
      rejected.put(key(id,tx),Util.getMillis());
   }
   private static void expire(long now) {
      rejected.values().removeIf(t->now-t>60000L);
      for(var it=PENDING_TRANSFERS.values().iterator();it.hasNext();){
         var p=it.next();
         if(p.claimed.cardinality()<p.partCount && now-p.lastSeenMillis>30000L){
            waiting.removeIf(job -> job.target() == p);
            it.remove();
            reject(p.id,p.transferId);
         }
      }
   }
   private static void sweepPages() {
      UPLOAD_QUEUE.removeIf(slot->slot.freed);
      ATLAS_PAGES.removeIf(page->{if(!page.used.isEmpty())return false;page.close();return true;});
   }
   private static int incompleteTransfers() {
      int active=0;
      for (PendingTransfer p : PENDING_TRANSFERS.values())
         if (p.claimed.cardinality()<p.partCount) active++;
      return active;
   }

   // Only the client thread owns this queue. Decoders never wait for the render thread to release permits.
   private static void pumpDecodes() {
      while (!waiting.isEmpty()) {
         Deferred job=waiting.getFirst();
         PendingTransfer p=job.target();
         if (PENDING_TRANSFERS.get(p.id)!=p) {waiting.removeFirst();continue;}
         if (!decodeBudget.tryAcquire()) return;
         waiting.removeFirst();
         try { job.enqueue().run(); }
         catch (java.util.concurrent.RejectedExecutionException stopped) {
            decodeBudget.release();
            reject(p.id,p.transferId);
         }
      }
   }

   private static void reap(){
      activeRagTextures.clear();
      if (STANDALONE_CACHE.isEmpty()) {
         boolean any=false;
         for (var slot:ragSlots) if(slot!=null){any=true;break;}
         if(!any)return;
      }
      CrowdRagdolls.collectActiveSkinTextures(activeRagTextures);
      for(int i=0;i<ragSlots.length;i++){
         ResourceLocation slot=ragSlots[i];
         if(slot==null || activeRagTextures.contains(slot)) continue;
         STANDALONE_CACHE.values().remove(slot);
         Minecraft.getInstance().getTextureManager().release(slot);
         CrowdRenderer.releaseSkin(slot);
         ragSlots[i]=null;
      }
   }
   private static final Skin DEFAULT_STEVE = new Skin("steve", ResourceLocation.withDefaultNamespace("textures/entity/player/wide/steve.png"), false);
   private static final Skin DEFAULT_ALEX = new Skin("alex", ResourceLocation.withDefaultNamespace("textures/entity/player/slim/alex.png"), true);

   private ClientSkinPacks() {
   }

   private static void ensureTickHook() {
      if (!tickHooked) {
         tickHooked = true;
         NeoForge.EVENT_BUS.addListener(ClientSkinPacks::onClientTick);
      }
   }

   private static void onClientTick(Post var0) {
      expire(Util.getMillis());pumpDecodes();reap();instantBudget=4;
      if (!UPLOAD_QUEUE.isEmpty()) {
         int var1 = 0;

         while (var1 < 32 && !UPLOAD_QUEUE.isEmpty()) {
            ClientSkinPacks.AtlasSlot var2 = UPLOAD_QUEUE.pollFirst();
            if (var2 != null && !var2.freed && !var2.uploaded) {
               var2.uploadNow();
               var1++;
            }
         }

         if (var1 > 0) {
            flushDirtyAtlases();
         }
      }
   }

   private static void flushDirtyAtlases() {
      for (ClientSkinPacks.AtlasPage var1 : ATLAS_PAGES) {
         var1.uploadIfDirty();
      }
   }

   private static ClientSkinPacks.AtlasSlot allocateSlot(String var0, int[] var1, boolean var2) {
      ClientSkinPacks.AtlasPage var3 = null;
      int var4 = -1;

      for (ClientSkinPacks.AtlasPage var6 : ATLAS_PAGES) {
         var4 = var6.allocate();
         if (var4 >= 0) {
            var3 = var6;
            break;
         }
      }

      if (var3 == null) {
         var3 = new AtlasPage(nextAtlasPageId++);
         ATLAS_PAGES.add(var3);
         var4 = var3.allocate();
      }

      ClientSkinPacks.AtlasSlot var7 = new ClientSkinPacks.AtlasSlot(var0, var3, var4, var1);
      SLOT_BY_NAME.put(var0, var7);
      if (var2) {
         var7.uploadNow();
      } else {
         UPLOAD_QUEUE.addLast(var7);
      }

      return var7;
   }

   static void reload() {
      ensureTickHook();
      if(loading){pendingReload=true;return;}
      if (!loading) {
         loading = true;
         Minecraft var0 = Minecraft.getInstance();
         Set var1 = Set.copyOf(EXAMPLES.keySet());
         CompletableFuture.<ClientSkinPacks.Catalog>supplyAsync(
            () -> { OpenWeapons.reloadConfig();OpenAnimations.reloadConfigOnly();
               return new Catalog(SkinPackFiles.load(),SkinPackFiles.loadExamples(var1));}, Util.backgroundExecutor()
            )
            .whenCompleteAsync((var0x, var1x) -> {
               loading = false;
               if (var1x == null) {
                  loadCatalog(EXAMPLES, var0x.examples(), ClientSkinPacks.Source.EXAMPLE);
                  clear(LOCAL);
                  loadCatalog(LOCAL, var0x.local(), ClientSkinPacks.Source.LOCAL);
                  flushDirtyAtlases();
               } else {
                  Bustling.LOGGER.warn("Could not reload Bustling skin packs", var1x);
               }

            revision++;
            if(var1x==null && var0.getSingleplayerServer()!=null)SkinPackNetwork.refreshLan(var0.getSingleplayerServer());
            if(pendingReload){pendingReload=false;reload();}
            }, var0);
      }
   }

   static int revision() {
      return revision;
   }

   static int loadedSkinCount() {
      int var0 = 0;

      for (ClientSkinPacks.LoadedPack var2 : LOCAL.values()) {
         var0 += var2.skins().size();
      }

      for (ClientSkinPacks.LoadedPack var5 : SERVER.values()) {
         var0 += var5.skins().size();
      }

      for (ClientSkinPacks.LoadedPack var6 : EXAMPLES.values()) {
         var0 += var6.skins().size();
      }

      return var0;
   }

   static boolean loading() {
      return loading;
   }

   static void receivePart(SkinPackNetwork.PartPacket part) {
      ensureTickHook();
      String id=part.id();int tx=part.transferId(),index=part.partIndex(),count=part.partCount(),total=part.totalSkins();
      if(id==null||!SkinPackFiles.ID.matcher(id).matches()||rejected.containsKey(key(id,tx))||SERVER.containsKey(id))return;
      if(total<1||total>512||count<1||count>32||index<0||index>=count||part.skins()==null||
         part.skins().isEmpty()||part.skins().size()>16||total>count*16||total<count) {reject(id,tx);return;}
      PendingTransfer p=PENDING_TRANSFERS.get(id);
      if(p!=null&&p.transferId!=tx){if(index!=0){reject(id,tx);return;}reject(id,p.transferId);p=null;}
      if(p==null){
         if((count>1 && incompleteTransfers()>=8) || SERVER.size()+PENDING_TRANSFERS.size()>=64 || remoteSkinCount+totalPendingSkins()+total>2048){
            reject(id,tx);return;
         }
         p=new PendingTransfer(tx,id,total,count);PENDING_TRANSFERS.put(id,p);
      }
      if(p.partCount!=count||p.totalSkins!=total){reject(id,tx);return;}
      if(p.claimed.get(index))return;
      if(p.reserved+part.skins().size()>total){reject(id,tx);return;}
      p.claimed.set(index);p.reserved+=part.skins().size();p.lastSeenMillis=Util.getMillis();
      if(index==0){p.name=part.name();p.description=part.description();}
      final PendingTransfer target=p;
      waiting.addLast(new Deferred(target, () -> CompletableFuture.supplyAsync(()->{
         try{return part.decodeSkins();}catch(IOException e){throw new java.util.concurrent.CompletionException(e);}
         finally { decodeBudget.release(); }
      },Util.backgroundExecutor()).whenCompleteAsync((decoded,failure)->{
         pumpDecodes();
         if(PENDING_TRANSFERS.get(id)!=target)return;
         if(failure!=null||decoded.size()!=part.skins().size()){reject(id,tx);return;}
         target.parts[index]=decoded;target.receivedSkins+=decoded.size();
         if(++target.receivedParts!=count)return;
         PENDING_TRANSFERS.remove(id);
         if(target.receivedSkins!=total||!SkinPackFiles.validName(target.name)||!SkinPackFiles.validDescription(target.description)){
            reject(id,tx);return;
         }
         var skins=new ArrayList<SkinPackFiles.Skin>(total);
         for(var list:target.parts)skins.addAll(list);
         receive(new SkinPackFiles.Pack(id,target.name,target.description,List.copyOf(skins)));
      },Minecraft.getInstance())));
      pumpDecodes();
   }

   static void receive(SkinPackFiles.Pack var0) {
      ensureTickHook();
      if(SERVER.size()+PENDING_TRANSFERS.size()<64&&!SERVER.containsKey(var0.id())&&remoteSkinCount+totalPendingSkins()+var0.skins().size()<=2048){
         ClientSkinPacks.LoadedPack var1 = loadTextures(var0, ClientSkinPacks.Source.SERVER);
         if (var1 != null) {
            SERVER.put(var0.id(), var1);
            remoteSkinCount = remoteSkinCount + var0.skins().size();
            flushDirtyAtlases();
            revision++;
         }
      }
   }

   static void clearRemote() {
      PENDING_TRANSFERS.clear();waiting.clear();rejected.clear();
      clear(SERVER);
      remoteSkinCount = 0;
      revision++;
   }

   private static void loadCatalog(Map<String, ClientSkinPacks.LoadedPack> var0, List<SkinPackFiles.Pack> var1, ClientSkinPacks.Source var2) {
      for (SkinPackFiles.Pack var4 : var1) {
         ClientSkinPacks.LoadedPack var5 = loadTextures(var4, var2);
         if (var5 != null) {
            var0.put(var4.id(), var5);
         }
      }
   }

   private static void clear(Map<String, ClientSkinPacks.LoadedPack> var0) {
      for (ClientSkinPacks.LoadedPack var2 : var0.values()) {
         for (ClientSkinPacks.WeightedSkin var4 : var2.skins()) {
            ClientSkinPacks.AtlasSlot var5 = var4.slot();
            var5.freed = true;
            var5.page.free(var5.tileIndex);
            SLOT_BY_NAME.remove(var5.key,var5);
            releaseStandalone(var5.key);
         }
      }

      var0.clear();sweepPages();
   }

   private static void releaseStandalone(String var0) {
      STANDALONE_CACHE.remove(var0);
      releaseNativeSkin(var0);
   }

   private static void releaseNativeSkin(String key) {
      Integer slot = NATIVE_CACHE.remove(key);
      if (slot != null && slot >= 0 && slot < nativeSlots.length) {
         ResourceLocation id = nativeSlots[slot];
         nativeSlots[slot] = null;
         if (id != null) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.getTextureManager() != null) {
               mc.getTextureManager().release(id);
            }
         }
      }
   }

   static void clearNativeSkins() {
      NATIVE_CACHE.clear();
      Minecraft mc = Minecraft.getInstance();
      TextureManager manager = mc == null ? null : mc.getTextureManager();
      for (int i = 0; i < nativeSlots.length; i++) {
         ResourceLocation id = nativeSlots[i];
         if (id != null) {
            nativeSlots[i] = null;
            if (manager != null) {
               manager.release(id);
            }
         }
      }
   }

   private static int allocateNativeSlot() {
      for (int i = 0; i < nativeSlots.length; i++) {
         if (nativeSlots[i] == null) {
            return i;
         }
      }
      Iterator<Entry<String, Integer>> it = NATIVE_CACHE.entrySet().iterator();
      if (it.hasNext()) {
         Entry<String, Integer> eldest = it.next();
         int slot = eldest.getValue();
         it.remove();
         ResourceLocation old = nativeSlots[slot];
         nativeSlots[slot] = null;
         if (old != null) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.getTextureManager() != null) {
               mc.getTextureManager().release(old);
            }
         }
         return slot;
      }
      return -1;
   }

   public static ResourceLocation nativeSkinTexture(Skin skin) {
      if (skin == null) return DEFAULT_STEVE.texture();
      ResourceLocation fallback = skin.slim() ? DEFAULT_ALEX.texture() : DEFAULT_STEVE.texture();
      AtlasSlot tile = SLOT_BY_NAME.get(skin.name());
      if (tile == null || tile.freed) {
         return skin.texture().getPath().startsWith("skin_pack_atlas/") ? fallback : skin.texture();
      }
      if (tile.pixels == null && tile.page.closed) {
         return fallback;
      }
      Integer cachedSlot = NATIVE_CACHE.get(tile.key);
      if (cachedSlot != null && cachedSlot >= 0 && cachedSlot < nativeSlots.length && nativeSlots[cachedSlot] != null) {
         return nativeSlots[cachedSlot];
      }
      int index = allocateNativeSlot();
      if (index < 0) return fallback;
      ResourceLocation id = ResourceLocation.fromNamespaceAndPath("bustling", "skin_pack_native/" + index + "_" + (++nativeTexSeq));
      TextureManager manager = Minecraft.getInstance().getTextureManager();
      int bound = org.lwjgl.opengl.GL11.glGetInteger(32873);
      int align = org.lwjgl.opengl.GL11.glGetInteger(3317);
      int row = org.lwjgl.opengl.GL11.glGetInteger(3314);
      int skipRows = org.lwjgl.opengl.GL11.glGetInteger(3315);
      int skipPixels = org.lwjgl.opengl.GL11.glGetInteger(3316);
      NativeImage image = null;
      DynamicTexture texture = null;
      boolean registered = false;
      try {
         image = new NativeImage(64, 64, false);
         int sx = (tile.tileIndex % PER_LINE) * PITCH + 1;
         int sy = (tile.tileIndex / PER_LINE) * PITCH + 1;
         for (int i = 0; i < 4096; i++) {
            int x = i % 64, y = i / 64;
            image.setPixelRGBA(x, y, tile.pixels != null ? tile.pixels[i] : tile.page.image.getPixelRGBA(sx + x, sy + y));
         }
         texture = new DynamicTexture(image);
         manager.register(id, texture);
         registered = true;
         nativeSlots[index] = id;
         NATIVE_CACHE.put(tile.key, index);
         return id;
      } catch (RuntimeException e) {
         return fallback;
      } finally {
         try {
            if (!registered) {
               if (texture != null) texture.close();
               else if (image != null) image.close();
            }
         } finally {
            org.lwjgl.opengl.GL11.glPixelStorei(3314, row);
            org.lwjgl.opengl.GL11.glPixelStorei(3315, skipRows);
            org.lwjgl.opengl.GL11.glPixelStorei(3316, skipPixels);
            org.lwjgl.opengl.GL11.glPixelStorei(3317, align);
            com.mojang.blaze3d.systems.RenderSystem.bindTexture(bound);
         }
      }
   }

   private static ClientSkinPacks.LoadedPack loadTextures(SkinPackFiles.Pack var0, ClientSkinPacks.Source var1) {
      ArrayList<WeightedSkin> var2 = new ArrayList<>(var0.skins().size());
      int var3 = 0;
      String var4 = "skin_pack/" + var1.name().toLowerCase(Locale.ROOT) + "/" + var0.id() + "/";

      try {
         int var5 = 0;

         for (SkinPackFiles.Skin var13 : var0.skins()) {
            String var8 = var4 + var5;
            ClientSkinPacks.AtlasSlot var9 = allocateSlot(var8, var13.pixels(), var5 < 4);
            var3 += var13.weight();
            var2.add(new ClientSkinPacks.WeightedSkin(new Skin(var8, var9.page.location, var13.slim()), var9, var3));
            var5++;
         }
      } catch (RuntimeException var10) {
         for (ClientSkinPacks.WeightedSkin var7 : var2) {
            var7.slot().freed = true;
            var7.slot().page.free(var7.slot().tileIndex);
            SLOT_BY_NAME.remove(var7.slot().key);
         }

         sweepPages();Bustling.LOGGER.warn("Could not load textures for skin pack {}", var0.id(),var10);
         return null;
      }

      ClientSkinPacks.Listing var11 = new ClientSkinPacks.Listing(var0.id(), var0.name(), var0.description(), var0.skins().size(), var1);
      return new ClientSkinPacks.LoadedPack(var11, List.copyOf(var2));
   }

   private static int freeRagSlot() {
      for(int i=0;i<ragSlots.length;i++) if(ragSlots[i]==null)return i;
      return -1;
   }

   public static ResourceLocation standaloneTexture(Skin skin) {
      if(skin==null)return DEFAULT_STEVE.texture();
      var fallback=skin.slim()?DEFAULT_ALEX.texture():DEFAULT_STEVE.texture();
      AtlasSlot tile=SLOT_BY_NAME.get(skin.name());
      if(tile==null||tile.freed)return skin.texture().getPath().startsWith("skin_pack_atlas/")?fallback:skin.texture();
      ResourceLocation cached=STANDALONE_CACHE.get(tile.key);
      if(cached!=null)return cached;
      int index=freeRagSlot();
      if(index<0){reap();index=freeRagSlot();}
      if(index<0)return fallback; // Never repurpose the skin of a live corpse or limb.
      ResourceLocation id=ResourceLocation.fromNamespaceAndPath("bustling","skin_pack_ragdoll/"+index);
      TextureManager manager=Minecraft.getInstance().getTextureManager();
      int bound=org.lwjgl.opengl.GL11.glGetInteger(32873);
      int align=org.lwjgl.opengl.GL11.glGetInteger(3317);
      int row=org.lwjgl.opengl.GL11.glGetInteger(3314);
      int skipRows=org.lwjgl.opengl.GL11.glGetInteger(3315);
      int skipPixels=org.lwjgl.opengl.GL11.glGetInteger(3316);
      NativeImage image=null;
      DynamicTexture texture=null;
      boolean registered=false;
      try {
         image=new NativeImage(64,64,false);
         int sx=(tile.tileIndex%PER_LINE)*PITCH+1,sy=(tile.tileIndex/PER_LINE)*PITCH+1;
         for(int i=0;i<4096;i++){
            int x=i%64,y=i/64;
            image.setPixelRGBA(x,y,tile.pixels!=null?tile.pixels[i]:tile.page.image.getPixelRGBA(sx+x,sy+y));
         }
         texture=new DynamicTexture(image);
         manager.register(id,texture);
         registered=true;
         ragSlots[index]=id;
         STANDALONE_CACHE.put(tile.key,id);
         return id;
      } catch(RuntimeException e){
         return fallback;
      } finally {
         try {
            if(!registered) {
               if(texture!=null)texture.close();
               else if(image!=null)image.close();
            }
         } finally {
            org.lwjgl.opengl.GL11.glPixelStorei(3314,row);
            org.lwjgl.opengl.GL11.glPixelStorei(3315,skipRows);
            org.lwjgl.opengl.GL11.glPixelStorei(3316,skipPixels);
            org.lwjgl.opengl.GL11.glPixelStorei(3317,align);
            com.mojang.blaze3d.systems.RenderSystem.bindTexture(bound);
         }
      }
   }

   static List<ClientSkinPacks.Listing> listings() {
      ArrayList var0 = new ArrayList();
      EXAMPLES.forEach((var1, var2) -> {
         if (!SERVER.containsKey(var1) && !LOCAL.containsKey(var1)) {
            var0.add(var2.listing());
         }
      });
      SERVER.values().forEach(var1 -> var0.add(var1.listing()));
      LOCAL.forEach((var1, var2) -> {
         if (!SERVER.containsKey(var1)) {
            var0.add(var2.listing());
         }
      });
      return var0;
   }

   static ClientSkinPacks.Listing listing(String var0) {
      if (YsmClientModels.isModelRow(var0)) {
         return YsmClientModels.listing(var0);
      } else {
         ClientSkinPacks.LoadedPack var1 = find(var0);
         return var1 == null ? null : var1.listing();
      }
   }

   private static ClientSkinPacks.LoadedPack find(String var0) {
      if (!SkinPackFiles.isPackRow(var0)) {
         return null;
      } else {
         String var1 = SkinPackFiles.packId(var0);
         ClientSkinPacks.LoadedPack var2 = SERVER.get(var1);
         if (var2 == null) {
            var2 = LOCAL.get(var1);
         }

         return var2 != null ? var2 : EXAMPLES.get(var1);
      }
   }

   static Skin previewSkin(String var0) {
      ClientSkinPacks.LoadedPack var1 = find(var0);
      if (var1 != null && !var1.skins().isEmpty()) {
         ClientSkinPacks.WeightedSkin var2 = var1.skins().getFirst();
         if(!ensureUploaded(var2.slot()))return null;
         return var2.skin();
      } else {
         return null;
      }
   }

   private static boolean ensureUploaded(AtlasSlot slot){
      if(slot==null||slot.freed)return false;
      if(!slot.uploaded){if(instantBudget<=0)return false;instantBudget--;slot.uploadNow();slot.page.uploadIfDirty();}
      return true;
   }
   static boolean hasResolvedPackSkin(Emitter e,int index) {
      if(e==null)return false;
      MobWeight m=CrowdRoster.pick(e,index);
      return m!=null&&(AppearanceModes.isDefault(m)||hasPackSkin(m));
   }
   static boolean translucent(Skin skin) {
      AtlasSlot s=skin==null?null:SLOT_BY_NAME.get(skin.name());
      return s!=null&&s.translucent;
   }

   public static Skin pickSkin(MobWeight var0, String var1, int var2) {
      ClientSkinPacks.LoadedPack var3 = var0 == null ? null : find(var0.id);
      if (var3 != null && !var3.skins().isEmpty()) {
         List var4 = var3.skins();
         long var5=java.util.Objects.hashCode(var1)*31L+var2-7046029254386353131L;
         var5 = (var5 ^ var5 >>> 30) * -4658895280553007687L;
         var5 = (var5 ^ var5 >>> 27) * -7723592293110705685L;
         int var7 = Math.floorMod(var5 ^ var5 >>> 31, ((ClientSkinPacks.WeightedSkin)var4.getLast()).upperBound());
         int var8 = 0;
         int var9 = var4.size() - 1;

         while (var8 < var9) {
            int var10 = var8 + var9 >>> 1;
            if (var7 < ((ClientSkinPacks.WeightedSkin)var4.get(var10)).upperBound()) {
               var9 = var10;
            } else {
               var8 = var10 + 1;
            }
         }

         ClientSkinPacks.WeightedSkin var13 = (ClientSkinPacks.WeightedSkin)var4.get(var8);
         if(!ensureUploaded(var13.slot()))return var13.skin().slim()?DEFAULT_ALEX:DEFAULT_STEVE;
         return var13.skin();
      } else {
         return null;
      }
   }

   public static Skin selectSkin(Emitter var0, int var1) {
      MobWeight var2 = CrowdRoster.pick(var0, var1);
      if (var2 != null && AppearanceModes.isDefault(var2)) {
         return "bustling:alex".equals(var2.id) ? DEFAULT_ALEX : DEFAULT_STEVE;
      } else {
         return pickSkin(var2, var0.id, var1);
      }
   }

   public static boolean hasPackSkin(MobWeight var0) {
      return var0 != null && find(var0.id) != null;
   }

   public static String entityId(String var0) {
      return !SkinPackFiles.isPackRow(var0) && !"bustling:steve".equals(var0) && !"bustling:alex".equals(var0) ? var0 : null;
   }

   public static void renderPlayer(PlayerModel<?> var0, PoseStack var1, VertexConsumer var2, int var3, int var4, int var5, boolean var6) {
      if(var6)syncLayers(var0);
      renderPlayerWithSlot(var0,var1,var2,var3,var4,var5,var6,null);
   }

   static void renderPlayer(PlayerModel<?> var0, PoseStack var1, VertexConsumer var2, int var3, int var4, int var5, boolean var6, Skin var7) {
      ClientSkinPacks.AtlasSlot var8 = var6 && var7 != null ? SLOT_BY_NAME.get(var7.name()) : null;
      if(var8!=null&&!ensureUploaded(var8))return;
      renderPlayerWithSlot(var0,var1,var2,var3,var4,var5,var6,var8);
   }

   private static void renderPlayerWithSlot(
      PlayerModel<?> var0, PoseStack var1, VertexConsumer var2, int var3, int var4, int var5, boolean var6, ClientSkinPacks.AtlasSlot var7
   ) {
      VertexConsumer var8=var2;
      if(var7!=null&&!var7.freed) {
         if(writer==null)writer=createWriter();
         var8=writer.bind(var2,var7.u0,var7.v0);
      }
      if (!var6) {
         var0.renderToBuffer(var1, (VertexConsumer)var8, var3, var4, var5);
      } else {
         setLayers(var0, true);

         try {
            var0.renderToBuffer(var1, (VertexConsumer)var8, var3, var4, var5);
         } finally {
            setLayers(var0, false);
         }
      }
   }

   private static void setLayers(PlayerModel<?> var0, boolean var1) {
      var0.hat.visible = var0.jacket.visible = var0.leftSleeve.visible = var0.rightSleeve.visible = var0.leftPants.visible = var0.rightPants.visible = var1;
   }
   static void syncLayers(PlayerModel<?> var0) {
         var0.hat.copyFrom(var0.head);
         var0.jacket.copyFrom(var0.body);
         var0.leftSleeve.copyFrom(var0.leftArm);
         var0.rightSleeve.copyFrom(var0.rightArm);
         var0.leftPants.copyFrom(var0.leftLeg);
         var0.rightPants.copyFrom(var0.rightLeg);
   }

   static void clearModels() {
      previewWide = null;
      previewSlim = null;
   }

   static PlayerModel<?> previewModel(boolean var0) {
      if (var0) {
         if (previewSlim == null) {
            previewSlim = bakePreview(true);
         }

         return previewSlim;
      } else {
         if (previewWide == null) {
            previewWide = bakePreview(false);
         }

         return previewWide;
      }
   }

   private static PlayerModel<?> bakePreview(boolean var0) {
      ModelLayerLocation var1 = var0 ? ModelLayers.PLAYER_SLIM : ModelLayers.PLAYER;
      ModelPart var2 = Minecraft.getInstance().getEntityModels().bakeLayer(var1);
      PlayerModel var3 = new PlayerModel(var2, var0);
      var3.young = false;setLayers(var3,false);
      return var3;
   }

   private static final class AtlasPage {
      final int pageIndex;
      final ResourceLocation location;
      final NativeImage image;
      final DynamicTexture texture;
      final BitSet used = new BitSet(1024);
      final BitSet dirtyTiles = new BitSet(1024);
      boolean closed;

      AtlasPage(int var1) {
         this.pageIndex = var1;
         this.location = ResourceLocation.fromNamespaceAndPath("bustling", "skin_pack_atlas/" + var1);
         this.image = new NativeImage(2048,2048,true);
         int bound=org.lwjgl.opengl.GL11.glGetInteger(32873);
         int alignment=org.lwjgl.opengl.GL11.glGetInteger(3317);
         DynamicTexture made=null;
         try {
            made=new DynamicTexture(image);texture=made;
            Minecraft.getInstance().getTextureManager().register(location,texture);
         }catch(RuntimeException|Error ex){if(made==null)image.close();else made.close();throw ex;}
         finally {restoreGL(bound,alignment);}
      }

      int allocate() {
         int var1 = this.used.nextClearBit(0);
         if (var1>=CAPACITY||closed) {
            return -1;
         } else {
            this.used.set(var1);
            return var1;
         }
      }

      void free(int var1) {
         if(var1>=0&&var1<CAPACITY){used.clear(var1);dirtyTiles.clear(var1);
         }
      }

      void writeTile(int var1, int[] var2) {
         if (!this.closed) {
            int x=var1%PER_LINE*PITCH,y=var1/PER_LINE*PITCH;
            for(int j=0;j<PITCH;j++)for(int i=0;i<PITCH;i++)
               image.setPixelRGBA(x+i,y+j,var2[64*Math.clamp(j-1,0,63)+Math.clamp(i-1,0,63)]);

            this.dirtyTiles.set(var1);
         }
      }

      void close() {
         if(!closed){closed=true;dirtyTiles.clear();Minecraft.getInstance().getTextureManager().release(location);CrowdRenderer.releaseSkin(location);}
      }
      static void restoreGL(int tex,int align) {
         org.lwjgl.opengl.GL11.glPixelStorei(3314,0);
         org.lwjgl.opengl.GL11.glPixelStorei(3315,0);
         org.lwjgl.opengl.GL11.glPixelStorei(3316,0);
         org.lwjgl.opengl.GL11.glPixelStorei(3317,align);
         com.mojang.blaze3d.systems.RenderSystem.bindTexture(tex);
      }
      void uploadIfDirty() {
         if(closed||dirtyTiles.isEmpty())return;
         int bound=org.lwjgl.opengl.GL11.glGetInteger(32873), align=org.lwjgl.opengl.GL11.glGetInteger(3317);
         try {
            texture.bind();
            for(int i=dirtyTiles.nextSetBit(0);i>=0;i=dirtyTiles.nextSetBit(i+1)) {
               int x=i%PER_LINE*PITCH,y=i/PER_LINE*PITCH;
               image.upload(0,x,y,x,y,PITCH,PITCH,false,true,false,false);
            }
            dirtyTiles.clear();
         } finally {restoreGL(bound,align);}
      }
   }

   static final class AtlasSlot {
      final String key;
      final ClientSkinPacks.AtlasPage page;
      final int tileIndex;
      final float u0;
      final float v0;
      int[] pixels; final boolean translucent;
      boolean uploaded;
      boolean freed;

      AtlasSlot(String var1, ClientSkinPacks.AtlasPage var2, int var3, int[] var4) {
         this.key = var1;
         this.page = var2;
         this.tileIndex = var3;
         this.u0=(var3%PER_LINE*PITCH+1)/2048f;
         this.v0=(var3/PER_LINE*PITCH+1)/2048f;
         pixels=var4;
         boolean semi=false;for(int pixel:var4){int alpha=pixel>>>24;if(alpha>0&&alpha<255){semi=true;break;}}
         translucent=semi;
      }

      void uploadNow() {
         if (!this.uploaded && !this.freed) {
            this.page.writeTile(this.tileIndex, this.pixels);
            this.uploaded = true;pixels=null;
         }
      }
   }

   private static AtlasVertexConsumer writer;
   private static boolean compatibleWriter(Class<?> api) {
      try {
         Class<?> format=com.mojang.blaze3d.vertex.VertexFormat.class;
         var push=api.getMethod("push",org.lwjgl.system.MemoryStack.class,long.class,int.class,format);
         var factory=api.getMethod("tryOf",VertexConsumer.class,format);
         var simple=api.getMethod("tryOf",VertexConsumer.class);
         return api.isInterface() && !java.lang.reflect.Modifier.isStatic(push.getModifiers())
              && push.getReturnType()==void.class && java.lang.reflect.Modifier.isStatic(factory.getModifiers())
              && factory.getReturnType()==api && java.lang.reflect.Modifier.isStatic(simple.getModifiers()) && simple.getReturnType()==api;
      }catch(ReflectiveOperationException|LinkageError|SecurityException ignored){return false;}
   }
   private static AtlasVertexConsumer createWriter(){
      try {
         if(net.neoforged.fml.ModList.get().isLoaded("sodium")){
            Class<?> api=Class.forName("net.caffeinemc.mods.sodium.api.vertex.buffer.VertexBufferWriter",false,ClientSkinPacks.class.getClassLoader());
            if(compatibleWriter(api))return (AtlasVertexConsumer)Class.forName("dev.bustling.SodiumAtlasWriter").getDeclaredConstructor().newInstance();
         }
      }catch(ReflectiveOperationException|LinkageError|SecurityException ignored){}
      return new AtlasVertexConsumer();
   }

   static class AtlasVertexConsumer implements VertexConsumer {
      VertexConsumer delegate;
      float u0,v0;
      final float cell=64f/2048f;
      AtlasVertexConsumer bind(VertexConsumer vc,float u,float v){delegate=vc;u0=u;v0=v;return this;}
      public VertexConsumer misc(com.mojang.blaze3d.vertex.VertexFormatElement el,int... values){delegate.misc(el,values);return this;}

      public VertexConsumer addVertex(float var1, float var2, float var3) {
         this.delegate.addVertex(var1, var2, var3);
         return this;
      }

      public VertexConsumer setColor(int var1, int var2, int var3, int var4) {
         this.delegate.setColor(var1, var2, var3, var4);
         return this;
      }

      public VertexConsumer setUv(float var1, float var2) {
         this.delegate.setUv(this.u0 + var1 * this.cell, this.v0 + var2 * this.cell);
         return this;
      }

      public VertexConsumer setUv1(int var1, int var2) {
         this.delegate.setUv1(var1, var2);
         return this;
      }

      public VertexConsumer setUv2(int var1, int var2) {
         this.delegate.setUv2(var1, var2);
         return this;
      }

      public VertexConsumer setNormal(float var1, float var2, float var3) {
         this.delegate.setNormal(var1, var2, var3);
         return this;
      }

      public void addVertex(float var1, float var2, float var3, int var4, float var5, float var6, int var7, int var8, float var9, float var10, float var11) {
         this.delegate.addVertex(var1, var2, var3, var4, this.u0 + var5 * this.cell, this.v0 + var6 * this.cell, var7, var8, var9, var10, var11);
      }
   }

   private record Catalog(List<SkinPackFiles.Pack> local, List<SkinPackFiles.Pack> examples) {
   }

   record Listing(String id, String name, String description, int count, ClientSkinPacks.Source source) {
      String rowId() {
         return this.source == ClientSkinPacks.Source.YSM ? YsmClientModels.rowId(this.id) : "bustling:skin_pack/" + this.id;
      }
   }

   private record LoadedPack(ClientSkinPacks.Listing listing, List<ClientSkinPacks.WeightedSkin> skins) {
   }

   private static final class PendingTransfer {
      final int transferId;
      final String id;
      final int totalSkins;
      final int partCount;
      final List<SkinPackFiles.Skin>[] parts;
      String name = "";
      String description = "";
      int receivedParts;
      int receivedSkins;
      long lastSeenMillis=Util.getMillis();
      int reserved;
      final BitSet claimed=new BitSet(32);
      PendingTransfer(int var1, String var2, int var3, int var4) {
         this.transferId = var1;
         this.id = var2;
         this.totalSkins = var3;
         this.partCount = var4;
         this.parts = new List[var4];
      }
   }

   static enum Source {
      LOCAL("skin_pack.local"),
      SERVER("skin_pack.server"),
      EXAMPLE("skin_pack.example"),
      YSM("skin_pack.ysm");

      final String label;

      private Source(String nullxx) {
         this.label = nullxx;
      }
   }

   private record WeightedSkin(Skin skin, ClientSkinPacks.AtlasSlot slot, int upperBound) {
   }
}
