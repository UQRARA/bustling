package dev.bustling;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.bustling.CrowdData.Emitter;
import dev.bustling.CrowdData.Emitter.MobWeight;
import dev.bustling.CrowdNavigation.MotionPose;
import dev.bustling.CrowdNavigation.RenderPoseState;
import dev.bustling.CrowdSampler.Ghost;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.Map.Entry;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;

final class OpenAnimations {
   static final String COMPAT_ID = "resource_pack_anim";
   private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
   private static final float DEG_TO_RAD = (float) (Math.PI / 180.0);
   private static final float RAD_TO_DEG = (float) (180.0 / Math.PI);
   private static final long MAX_CONFIG_BYTES = 524288L;
   private static final int MAX_ANIM_FILE_CHARS = 4 * 1024 * 1024;
   private static final int MAX_EXPR_DEPTH = 64;
   static final int B_HEAD = 0;
   static final int B_BODY = 1;
   static final int B_LARM = 2;
   static final int B_RARM = 3;
   static final int B_LLEG = 4;
   static final int B_RLEG = 5;
   static final int B_HAT = 6;
   static final int B_JACKET = 7;
   static final int B_LSLEEVE = 8;
   static final int B_RSLEEVE = 9;
   static final int B_LPANTS = 10;
   static final int B_RPANTS = 11;
   static final int B_ROOT = 12;
   static final int BASE_BONE_COUNT = 6;
   static final int BONE_COUNT = 12;
   static final int PROPS_PER_BONE = 9;
   private static final String[] JEM_STANDARD_PATHS = new String[]{"minecraft:optifine/cem/player.jem", "minecraft:emf/cem/player.jem"};
   private static final String[] JEM_SLIM_PATHS = new String[]{"minecraft:optifine/cem/player_slim.jem", "minecraft:emf/cem/player_slim.jem"};
   private static volatile OpenAnimations.ConfigData config = OpenAnimations.ConfigData.createDefault();
   private static volatile Set<String> blacklistNs = Set.of();
   private static volatile OpenAnimations.CompiledBundle activeBundle = OpenAnimations.CompiledBundle.EMPTY;
   private static boolean initialized;
   private static final float[] SAVED_BONES = new float[108];
   private static final float[] BASE_BONES = new float[108];
   private static final float[] OUT_VEC = new float[3];
   private static boolean poseActive;
   private static final OpenAnimations.EvalContext JEM_CTX = new OpenAnimations.EvalContext();

   private OpenAnimations() {
   }

   static void init(IEventBus var0) {
      if (!initialized) {
         initialized = true;
         if (FMLEnvironment.dist.isClient()) {
            OpenAnimations.ClientLoader.register(var0);
         }
      }
   }

   static Path configPath() {
      return FMLPaths.CONFIGDIR.get().resolve("bustling/animations.json");
   }

   static Path localDir() {
      return FMLPaths.CONFIGDIR.get().resolve("bustling/animations");
   }

   static boolean configured(){return config.enabled;}
   static int loadedCount(){
      var b=activeBundle;
      return b.jemWide.size()+b.jemSlim.size()+b.clips.size();
   }
   static void onCompatChanged(boolean on){
      starts.clear();
      if(!on){activeBundle=CompiledBundle.EMPTY;return;}
      java.util.concurrent.CompletableFuture.runAsync(OpenAnimations::reloadConfigOnly)
         .thenRun(()->Minecraft.getInstance().execute(()->{
            if(WorldSystem.isCompatDisabled("resource_pack_anim"))activeBundle=CompiledBundle.EMPTY;
         }));
   }
   static synchronized void reloadConfigOnly() {
      try {
         Minecraft var0 = Minecraft.getInstance();
         if (var0 != null && var0.getResourceManager() != null) {
            reloadFromResources(var0.getResourceManager());
         } else {
            loadConfigFrom(configPath(),true);
            reloadLocalOnly(localDir());
         }
      } catch (Throwable var1) {
         Bustling.LOGGER.debug("Deferred OpenAnimations reload: {}", var1.toString());
      }
   }

   static void loadConfigFrom(Path var0, boolean var1) {
      OpenAnimations.ConfigData var2 = null;
      if (var0 != null) {
         try {
            if (Files.isRegularFile(var0)) {
               long var3 = Files.size(var0);
               if (var3 > 524288L) {
                  Bustling.LOGGER.warn("Skipping oversized Bustling animations.json ({} bytes)", var3);
               } else {
                  var2 = (OpenAnimations.ConfigData)GSON.fromJson(Files.readString(var0, StandardCharsets.UTF_8), OpenAnimations.ConfigData.class);
               }
            } else if (var1) {
               OpenAnimations.ConfigData var6 = OpenAnimations.ConfigData.createDefault();
               Files.createDirectories(var0.getParent());
               Files.createDirectories(var0.getParent().resolve("animations"));
               Files.writeString(var0, GSON.toJson(var6), StandardCharsets.UTF_8);
               var2 = var6;
            }
         } catch (RuntimeException | IOException var5) {
            Bustling.LOGGER.warn("Failed reading Bustling animations.json: {}", var5.getMessage());
         }
      }

      applyConfig(var2 != null ? var2 : OpenAnimations.ConfigData.createDefault());
   }

   private static void applyConfig(OpenAnimations.ConfigData var0) {
      if (var0.blendMode == null || var0.blendMode.isBlank()) {
         var0.blendMode = "overlay";
      }

      if (!Float.isFinite(var0.intensity)) {
         var0.intensity = 1.0F;
      }

      var0.intensity = Math.clamp(var0.intensity, 0.0F, 2.5F);
      if (var0.extraJemPaths == null) {
         var0.extraJemPaths = new ArrayList<>();
      }

      if (var0.extraKeyframePaths == null) {
         var0.extraKeyframePaths = new ArrayList<>();
      }

      if (var0.blacklistNamespaces == null) {
         var0.blacklistNamespaces = new ArrayList<>();
      }

      if (var0.states == null) {
         var0.states = new LinkedHashMap<>();
      }

      if (var0.packs == null) {
         var0.packs = new LinkedHashMap<>();
      }

      config = var0;
      LinkedHashSet var1 = new LinkedHashSet();

      for (String var3 : var0.blacklistNamespaces) {
         if (var3 != null && !var3.isBlank()) {
            var1.add(var3.trim().toLowerCase(Locale.ROOT));
         }
      }

      blacklistNs = Set.copyOf(var1);
   }

   static OpenAnimations.ConfigData config() {
      return config;
   }

   // Restrict discovery to player profiles. A mob's idle or a camera-only track must never drive a crowd.
   private static final List<String> PLAYER_FILES = List.of(
      "minecraft:punchy/animations/player.animation.json",
      "minecraft:punchy/animations/movement.animation.json",
      "minecraft:punchy/animations/sword.animation.json",
      "punchy_moves:animations/creator/player-general.animation.json"
   );

   private static boolean isPunchy(ResourceLocation id) {
      return ("punchy_moves".equals(id.getNamespace()) && id.getPath().startsWith("animations/"))
          || ("minecraft".equals(id.getNamespace()) && id.getPath().startsWith("punchy/animations/"));
   }

   // Discovery is the lowest priority. Keep private state bindings separate from the pack's raw clip names.
   private static void discoverPlayerFiles(ResourceManager resources, Map<String,BedrockClip> clips,
                                            Map<String,String> states, ConfigData options) {
      Map<String,BedrockClip> found = new LinkedHashMap<>();
      Map<String,String> aliases = new LinkedHashMap<>();
      for (String path : PLAYER_FILES) {
         ResourceLocation id = ResourceLocation.tryParse(path);
         if (id == null || blacklistNs.contains(id.getNamespace()) || options.extraKeyframePaths.stream().anyMatch(p->id.equals(ResourceLocation.tryParse(p))))continue;
         resources.getResource(id).ifPresent(resource -> {
            try (BufferedReader reader = resource.openAsReader()) {
               parsePunchy(JsonParser.parseString(readBounded(reader)), found, aliases, id, true);
            } catch (Exception | StackOverflowError bad) {
               Bustling.LOGGER.warn("Skipping player animation {}: {}", id, bad.toString());
            }
         });
      }
      if (!found.isEmpty()) {
         clips.putAll(found);
         states.putAll(aliases);
      }
   }

   private static void parsePunchy(JsonElement data, Map<String,BedrockClip> dest, Map<String,String> states,
                                   ResourceLocation source, boolean automatic) {
      if (!data.isJsonObject() || !data.getAsJsonObject().has("animations")) return;
      JsonObject all = data.getAsJsonObject().getAsJsonObject("animations");
      int count = 0;
      for (Entry<String,JsonElement> entry : all.entrySet()) {
         String key = entry.getKey();
         String state = switch (key.toLowerCase(Locale.ROOT)) {
            case "idle" -> "idle";
            case "walking", "walk", "slow_forward" -> "walk";
            case "sprinting", "sprint", "run","normal_forward","punchy_moves_sprint" -> "run";
            case "swim", "swimming", "swiming" -> "swim";
            case "crouch", "sneak" -> "crouch";
            case "attack_1" -> "melee";
            default -> null;
         };
         // Only recognized, useful tracks are compiled by default. Explicit paths retain other named clips.
         if (automatic && state == null) continue;
         if (!entry.getValue().isJsonObject()) continue;
         JsonObject single = new JsonObject();
         single.add(key, entry.getValue());
         JsonObject wrap = new JsonObject();
         wrap.add("animations", single);
         Map<String,BedrockClip> parsed = new LinkedHashMap<>();
         try {
            parseBedrockFile(wrap, parsed, new LinkedHashMap<>());
         } catch (RuntimeException | StackOverflowError bad) {
            Bustling.LOGGER.warn("Skipping malformed clip {} in {}", key, source);
            continue;
         }
         BedrockClip raw = parsed.get(key);
         if (raw == null || !Float.isFinite(raw.length)) continue;
         // Punchy translations include first-person camera-space and item offsets (often > 15 pixels).
         // Preserve the vanilla shoulder/hip pivots and the existing world-space weapon attachment.
         List<BoneTrack> suitable = new ArrayList<>();
         for (BoneTrack track : raw.tracks) {
            if (track.bone >= 0 && track.bone < BASE_BONE_COUNT && track.rotation != null)
               suitable.add(new BoneTrack(track.bone, track.rotation, null, null));
         }
         if (suitable.isEmpty()) continue;
         BedrockClip clip = new BedrockClip(key, raw.loop, raw.length, List.copyOf(suitable));
         clip.punchy = true;
         dest.put(key,clip);
         if (state != null) states.put(state,key);
         count++;
      }
      Bustling.LOGGER.info("[Bustling] Player animations {}: {} usable rotation clips",source,count);
   }

   private static float boundedRotation(float degrees, float limit) {
      if (!Float.isFinite(degrees)) return 0;
      return Math.max(-limit, Math.min(limit, degrees)) * DEG_TO_RAD;
   }

   private static void applyPlayerClip(BedrockClip clip, PlayerModel<?> model,String state,float sample,float progress,float gain,float move,boolean replace) {
      boolean attack="melee".equals(state);
      boolean stride="walk".equals(state)||"run".equals(state)||"panic".equals(state);
      float strength=Math.clamp(gain*(attack?.19f:.32f),0f,.85f);
      if(attack){
         if(clip.length>2 && clip.name.toLowerCase(Locale.ROOT).contains("attack_1"))sample=.24f+.65f*progress;
         strength*=(float)Math.sin(progress*Math.PI);
      }else if(stride)strength*=Math.min(1,move*2);
      JEM_CTX.animTime=sample;
      for(int i=0;i<clip.tracks.size();i++){
         BoneTrack track=clip.tracks.get(i);int b=track.bone;
         if(protectedBone(b)||(attack&&b!=B_RARM))continue;
         ModelPart part=bonePart(model,b);
         if(part==null)continue;
         track.rotation.sample(sample,JEM_CTX,OUT_VEC);
         float x=boundedRotation(OUT_VEC[0],b<=B_BODY?22f:attack?85f:52f);
         float y=boundedRotation(OUT_VEC[1],35f),z=boundedRotation(OUT_VEC[2],45f);
         int base=b*9+3;
         // Use the already scaled pose as the gait reference and keep amplitudes constructive.
         if(stride&&b>=2&&b<=5&&x*BASE_BONES[base]<0)x=-x;
         if(replace) {
            part.xRot=BASE_BONES[base]+(x-BASE_BONES[base])*strength;
            part.yRot=BASE_BONES[base+1]+(y-BASE_BONES[base+1])*strength;
            part.zRot=BASE_BONES[base+2]+(z-BASE_BONES[base+2])*strength;
            if(b==B_BODY)resetShoulders(model);
         }else{part.xRot+=x*strength;part.yRot+=y*strength;part.zRot+=z*strength;}
      }
      followBase(model);
   }
   private static boolean leftLocked,rightLocked;
   private static int outerMask;
   private static void followBase(PlayerModel<?> model){
      for(int i=6;i<12;i++)if((outerMask & (1<<i))==0)bonePart(model,i).copyFrom(bonePart(model,i-6));
   }
   private static boolean protectedBone(int bone){
      return (leftLocked&&(bone==B_LARM||bone==8))||(rightLocked&&(bone==B_RARM||bone==9));
   }
   private static void resetShoulders(PlayerModel<?> m){
      if(!leftLocked){m.leftArm.x=5;m.leftArm.z=0;}
      if(!rightLocked){m.rightArm.x=-5;m.rightArm.z=0;}
   }
   private static final class Start {
      BedrockClip clip; String state;double begin;
   }
   private static final java.util.WeakHashMap<Emitter,it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<Start>> starts=new java.util.WeakHashMap<>();
   private static float elapsed(Emitter emitter,int actor,BedrockClip clip,String state,double time){
      var actors=starts.get(emitter);
      if(clip==null||clip.loop==Loop.LOOP){if(actors!=null)actors.remove(actor);return 0;}
      if(actors==null){actors=new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<>();starts.put(emitter,actors);}
      Start stamp=actors.get(actor);
      if(stamp==null){if(actors.size()>16384)actors.clear();stamp=new Start();actors.put(actor,stamp);}
      if(stamp.clip!=clip||!state.equals(stamp.state)||time<stamp.begin) {
         stamp.begin=time;stamp.clip=clip;stamp.state=state;
      }
      return (float)(time-stamp.begin);
   }

   private static String readBounded(Reader var0) throws IOException {
      StringBuilder var1 = new StringBuilder(4096);
      char[] var2 = new char[4096];

      int var3;
      while ((var3 = var0.read(var2)) != -1) {
         if (var1.length() + var3 > MAX_ANIM_FILE_CHARS) {
            throw new IOException("Animation file exceeds 4 Mi characters");
         }

         var1.append(var2, 0, var3);
      }

      return var1.toString();
   }

   static synchronized void reloadFromResources(ResourceManager var0) {
      try {
         loadConfigFrom(configPath(), true);
      } catch (Throwable var19) {
      }

      OpenAnimations.ConfigData var1 = config;
      if (!var1.enabled || WorldSystem.isCompatDisabled("resource_pack_anim")) {
         activeBundle = OpenAnimations.CompiledBundle.EMPTY;
      } else {
         ArrayList var2 = new ArrayList();
         ArrayList var3 = new ArrayList();
         Map<String,BedrockClip> var4 = new LinkedHashMap<>();
         Map<String,String> var5 = new LinkedHashMap<>();
         Map<String,String> fallbackStates = new LinkedHashMap<>();
         LinkedHashMap<String,Map<String,String>> var6 = new LinkedHashMap<>();
         String var7 = var1.blendMode;
         float var8 = var1.intensity;
         if (var0 != null) {
            ArrayList<ManifestEntry> var9 = new ArrayList<>();

            try {
               var var10 = var0.listResources("bustling", var0x -> var0x.getPath().equals("bustling/animations.json"));

               for (Entry var12 : var10.entrySet()) {
                  String var13 = ((ResourceLocation)var12.getKey()).getNamespace().toLowerCase(Locale.ROOT);
                  if (!blacklistNs.contains(var13)) {
                     try (BufferedReader var14 = ((Resource)var12.getValue()).openAsReader()) {
                        OpenAnimations.PackManifest var15 = (OpenAnimations.PackManifest)GSON.fromJson(readBounded(var14), OpenAnimations.PackManifest.class);
                        if (var15 != null) {
                           var9.add(new OpenAnimations.ManifestEntry(var13, var15));
                        }
                     } catch (Exception var24) {
                        Bustling.LOGGER.warn("Invalid Bustling animation manifest {}: {}", var12.getKey(), var24.getMessage());
                     }
                  }
               }
            } catch (Throwable var25) {
            }

            var9.sort(Comparator.comparingInt(var0x -> var0x.manifest.priority));
            if (var1.loadResourcePackJem) {
               for (String var51 : JEM_STANDARD_PATHS) {
                  loadJemResource(var0, var51, var2);
               }

               for (String var52 : JEM_SLIM_PATHS) {
                  loadJemResource(var0, var52, var3);
               }

               for (String var43 : var1.extraJemPaths) {
                  loadJemResource(var0, var43, var2);
               loadJemResource(var0,var43,var3);
               }
            }

            if (var1.loadResourcePackKeyframes) {
               if (var1.autoDetectPlayerPacks) discoverPlayerFiles(var0, var4, fallbackStates, var1);
               try {
                  var var36 = var0.listResources("bustling_animations", var0x -> var0x.getPath().endsWith(".json"));

                  for (Entry var49 : var36.entrySet()) {
                     String var53 = ((ResourceLocation)var49.getKey()).getNamespace().toLowerCase(Locale.ROOT);
                     if (!blacklistNs.contains(var53)) {
                        try (BufferedReader var58 = ((Resource)var49.getValue()).openAsReader()) {
                           parseBedrockFile(JsonParser.parseString(readBounded(var58)), var4, var5);
                        } catch (Exception var21) {
                           Bustling.LOGGER.warn("Invalid Bustling animation JSON {}: {}", var49.getKey(), var21.getMessage());
                        }
                     }
                  }
               } catch (Throwable var22) {
               }

               for (String var45 : var1.extraKeyframePaths) {
                  loadKeyframeResource(var0, var45, var4, var5);
               }
            }

            for (OpenAnimations.ManifestEntry var46 : var9) {
               OpenAnimations.PackManifest var50 = var46.manifest;
               if (var50.blendMode != null && !var50.blendMode.isBlank()) {
                  var7 = var50.blendMode;
               }

               if (var50.intensity != null && Float.isFinite(var50.intensity)) {
                  var8 = Math.clamp(var50.intensity, 0.0F, 2.5F);
               }

               if (var50.jem != null) {
                  for (String var59 : var50.jem) {
                     loadJemResource(var0, qualify(var46.ns, var59), var2);
                     loadJemResource(var0,qualify(var46.ns,var59),var3);
                  }
               }

               if (var50.keyframes != null) {
                  for (String var60 : var50.keyframes) {
                     loadKeyframeResource(var0, qualify(var46.ns, var60), var4, var5);
                  }
               }

               if (var50.states != null) {
                  for (Entry var61 : var50.states.entrySet()) {
                     if (var61.getKey() != null && !((String)var61.getKey()).startsWith("_") && var61.getValue() != null) {
                        var5.put(((String)var61.getKey()).toLowerCase(Locale.ROOT), (String)var61.getValue());
                     }
                  }
               }

               if (var50.packs != null) {
                  for (Entry var62 : var50.packs.entrySet()) {
                     if (var62.getKey() != null && var62.getValue() != null) {
                        var6.computeIfAbsent((String)var62.getKey(), var0x -> new LinkedHashMap()).putAll((Map)var62.getValue());
                     }
                  }
               }
            }
         }

         loadLocalFiles(localDir(), var2, var3, var4, var5);
         fallbackStates.forEach(var5::putIfAbsent);

         for (Entry var39 : var1.states.entrySet()) {
            if (var39.getKey() != null && !((String)var39.getKey()).startsWith("_") && var39.getValue() != null && !((String)var39.getValue()).isBlank()) {
               var5.put(((String)var39.getKey()).toLowerCase(Locale.ROOT), (String)var39.getValue());
            }
         }

         for (Entry var40 : var1.packs.entrySet()) {
            if (var40.getKey() != null && var40.getValue() != null) {
               var6.computeIfAbsent((String)var40.getKey(), var0x -> new LinkedHashMap()).putAll((Map)var40.getValue());
            }
         }

         boolean var32 = "replace".equalsIgnoreCase(var7);
         activeBundle = new OpenAnimations.CompiledBundle(
            List.copyOf(var2), List.copyOf(var3), Map.copyOf(var4), Map.copyOf(var5), copyNested(var6), var32, var8, var1.respectCombatAndProps
         );
         if (!activeBundle.isEmpty()) {
            Bustling.LOGGER
               .info(
                  "[Bustling] Loaded open crowd animations: {} JEM(wide), {} JEM(slim), {} keyframe clips, {} state bindings",
                  new Object[]{var2.size(), var3.size(), var4.size(), var5.size()}
               );
         }
      }
   }

   static void reloadLocalOnly(Path var0) {
      ArrayList var1 = new ArrayList();
      ArrayList var2 = new ArrayList();
      LinkedHashMap var3 = new LinkedHashMap();
      LinkedHashMap var4 = new LinkedHashMap();
      loadLocalFiles(var0, var1, var2, var3, var4);
      OpenAnimations.ConfigData var5 = config;

      for (Entry var7 : var5.states.entrySet()) {
         if (var7.getKey() != null && !((String)var7.getKey()).startsWith("_") && var7.getValue() != null && !((String)var7.getValue()).isBlank()) {
            var4.put(((String)var7.getKey()).toLowerCase(Locale.ROOT), (String)var7.getValue());
         }
      }

      activeBundle = new OpenAnimations.CompiledBundle(
         List.copyOf(var1),
         List.copyOf(var2),
         Map.copyOf(var3),
         Map.copyOf(var4),
         copyNested(var5.packs),
         "replace".equalsIgnoreCase(var5.blendMode),
         var5.intensity,
         var5.respectCombatAndProps
      );
   }

   private static void loadLocalFiles(
      Path var0,
      List<OpenAnimations.JemProgram> var1,
      List<OpenAnimations.JemProgram> var2,
      Map<String, OpenAnimations.BedrockClip> var3,
      Map<String, String> var4
   ) {
      if (var0 != null && Files.isDirectory(var0)) {
         try (Stream<Path> var5 = Files.list(var0)) {
            for (Path var7 : var5.filter(var0x -> Files.isRegularFile(var0x)).sorted().toList()) {
               String var8 = var7.getFileName().toString().toLowerCase(Locale.ROOT);

               try {
                  if (Files.size(var7) > MAX_ANIM_FILE_CHARS) {
                     Bustling.LOGGER.warn("Skipping oversized crowd animation {}", var7.getFileName());
                  } else {
                     String var9;
                     try (BufferedReader input = Files.newBufferedReader(var7, StandardCharsets.UTF_8)) {var9 = readBounded(input);}
                     if (var8.endsWith(".jem")) {
                        OpenAnimations.JemProgram var10 = parseJem(JsonParser.parseString(var9));
                        if (var10 != null) {
                           if (!var8.contains("slim") && !var8.contains("alex")) {
                              var1.add(var10);
                           } else {
                              var2.add(var10);
                           }
                        }
                     } else if (var8.endsWith(".json")) {
                     var bindings=new LinkedHashMap<String,String>();
                     parseBedrockFile(JsonParser.parseString(var9),var3,bindings);
                     var4.putAll(bindings);
                     }
                  }
               } catch (Exception var12) {
                  Bustling.LOGGER.warn("Could not load local crowd animation {}: {}", var7.getFileName(), var12.getMessage());
               }
            }
         } catch (IOException var14) {
         }
      }
   }

   private static void loadJemResource(ResourceManager var0, String var1, List<OpenAnimations.JemProgram> var2) {
      ResourceLocation var3 = ResourceLocation.tryParse(var1);
      if (var3 != null && !blacklistNs.contains(var3.getNamespace().toLowerCase(Locale.ROOT))) {
         var0.getResource(var3).ifPresent(var2x -> {
            try (BufferedReader var3x = var2x.openAsReader()) {
               OpenAnimations.JemProgram var4 = parseJem(JsonParser.parseString(readBounded(var3x)));
               if (var4 != null) {
                  var2.add(var4);
               }
            } catch (Exception var8) {
               Bustling.LOGGER.warn("Could not parse JEM animation {}: {}", var3, var8.getMessage());
            }
         });
      }
   }

   private static void loadKeyframeResource(ResourceManager var0, String var1, Map<String, OpenAnimations.BedrockClip> var2, Map<String, String> var3) {
      ResourceLocation var4 = ResourceLocation.tryParse(var1);
      if (var4 != null && !blacklistNs.contains(var4.getNamespace().toLowerCase(Locale.ROOT))) {
         var0.getResource(var4).ifPresent(var3x -> {
            try (BufferedReader var4x = var3x.openAsReader()) {
               JsonElement data = JsonParser.parseString(readBounded(var4x));
               if (isPunchy(var4)) parsePunchy(data,var2,var3,var4,false);
               else parseBedrockFile(data,var2,var3);
            } catch (Exception var9) {
               Bustling.LOGGER.warn("Could not parse keyframe animation {}: {}", var4, var9.getMessage());
            }
         });
      }
   }

   private static String qualify(String var0, String var1) {
      return var1 != null && var1.contains(":") ? var1 : var0 + ":" + var1;
   }

   private static Map<String, Map<String, String>> copyNested(Map<String, Map<String, String>> var0) {
      HashMap var1 = new HashMap();
      if (var0 != null) {
         for (Entry var3 : var0.entrySet()) {
            if (var3.getKey() != null && var3.getValue() != null) {
               HashMap var4 = new HashMap();

               for (Entry var6 : ((Map<?,?>)var3.getValue()).entrySet()) {
                  if (var6.getKey() != null && var6.getValue() != null) {
                     var4.put(((String)var6.getKey()).toLowerCase(Locale.ROOT), (String)var6.getValue());
                  }
               }

               var1.put((String)var3.getKey(), Map.copyOf(var4));
            }
         }
      }

      return Map.copyOf(var1);
   }

   static void beginPose(PlayerModel<?> var0, PoseStack var1, Emitter var2, Ghost var3, RenderPoseState var4, boolean var5) {
      beginPose(var0,var1,var2,var3,var4,var5,var3==null?0:var3.gait(),false,false,false,false);
   }
   static void beginPose(PlayerModel<?> var0,PoseStack var1,Emitter var2,Ghost var3,RenderPoseState var4,boolean var5,
                         float gait,boolean leftBusy,boolean rightBusy,boolean bow,boolean far) {
      poseActive=false;outerMask=0;
      if (!far && !WorldSystem.isCompatDisabled("resource_pack_anim")) {
         OpenAnimations.CompiledBundle var6 = activeBundle;
         if (config.enabled && !var6.isEmpty() && var0 != null && var3 != null && !(var6.intensity <= 0.001F)) {
            saveAllBones(var0, SAVED_BONES);
            System.arraycopy(SAVED_BONES, 0, BASE_BONES, 0, SAVED_BONES.length);
            poseActive = true;
            float var7 = var3.move();
            MotionPose var8 = var4 != null ? var4.transition : null;
            boolean var9 = var7 == -3.0F || var8 != null && var8.seat > 0.4F;
            boolean var10 = var7 == -4.0F || var8 != null && var8.sleep > 0.4F;
            boolean var11 = var2 != null && CrowdRoster.mount(var2, var3.idx()) != null;
            boolean floating = CrowdWater.floating(var7);
            boolean var13 = var8 != null && var8.crouch > 0.3F;
            boolean var14 = var8 != null && var8.panic > 0.3F;
            boolean var15 = var4 != null && var4.holdingGun;
            boolean var16=var4!=null&&var4.aimingRanged;
            boolean var17 = var4 != null && var4.reloadingGun;
            float var18 = var4 != null ? var4.aggroSwing : 0.0F;
            boolean var19 = var4 == null || var4.activeAnim;
            float var20=floating?CrowdWater.swimBlend(var7):Math.clamp(var7,0f,1f);
            float var21=floating?0:CrowdPace.runBlend(var7);
            double var22 = var19 ? CrowdNavigation.animationTime() : 0.0;
            double var24 = var3.idx() * 2.3999632297;
            boolean shield=var4!=null&&var4.blockingShield;
            boolean both=var15||var16||var17;
            leftLocked=var6.respectCombatAndProps&&(leftBusy||shield||both);
            rightLocked=var6.respectCombatAndProps&&(rightBusy||both||(var4!=null&&var4.cavalryCharging));
            boolean var26=leftLocked||rightLocked;
            boolean var27 = var6.respectCombatAndProps && (var9 || var10 || var11);
            List var28 = !var6.jemSlim.isEmpty() && isSlim(var0) ? var6.jemSlim : var6.jemWide;
            String state=resolveStateName(var20,var21,var9,var10,var11,floating&&var20>.12f,var13,var14,var15,var16,var17,var18);
            if(!var27&&!var15&&!var17&&var18<=.01f) {
               if(shield)state="shield_block";
               else if(bow&&var16)state="bow_aim";
            }
            BedrockClip clip=var6.clips.isEmpty()?null:resolveClip(var6,var2,var3.idx(),state);
            if(clip==null&&(state.equals("shield_block")||state.equals("bow_aim"))){
               state=var20>.12f?(var21>.35f?"run":"walk"):"idle";
               clip=resolveClip(var6,var2,var3.idx(),state);
            }
            boolean jem=!var28.isEmpty()&&!var27;
            if(jem||(clip!=null&&clip.usesMolang)) {
               JEM_CTX.load(BASE_BONES,var0.head.yRot*RAD_TO_DEG,var0.head.xRot*RAD_TO_DEG,gait,var3.idx(),var3.x(),var3.y(),var3.z(),var22,
                  var20,var21,var9,var10,var11,floating,var13,
                  var18 > 0.0F ? Math.clamp(1.0F - var18, 0.0F, 1.0F) : 0.0F,var4!=null&&var4.hurt,var2!=null&&CrowdSizes.isSmall(var2,var3.idx()));
            }
            if(jem) {
               for(int i=0;i<var28.size();i++)((JemProgram)var28.get(i)).execute(JEM_CTX);
               if(var6.replace&&JEM_CTX.touched[13])resetShoulders(var0);
               JEM_CTX.applyTo(var0,BASE_BONES,var6.replace,var6.intensity,var26);
               followBase(var0);
            }
            float since=elapsed(var2,var3.idx(),clip,state,var22);
            if(clip!=null) {
               float progress=Math.clamp(1-var18,0f,1f);
               float sample;
               if(state.equals("melee"))sample=progress*clip.length;
               else if(clip.loop==Loop.LOOP){
                  if(clip.punchy&&(state.equals("walk")||state.equals("run")||state.equals("panic"))){
                     double cycles=gait/(Math.PI*2);sample=(float)(cycles-Math.floor(cycles))*clip.length;
                  } else sample=(float)((var22+var24*.17)%Math.max(.001f,clip.length));
               } else {
                  if(clip.loop==Loop.ONCE&&since>clip.length)return;
                  sample=Math.min(since,clip.length);
               }
               if(clip.usesMolang){JEM_CTX.clearVars();System.arraycopy(BASE_BONES,0,JEM_CTX.bones,0,BASE_BONES.length);}
               if(clip.punchy)applyPlayerClip(clip,var0,state,sample,progress,var6.intensity,var20,var6.replace);
               else {
                  if(state.equals("melee"))leftLocked=true;
                  clip.apply(var0,var1,sample,var20,var21,var13,floating,var11,var6.replace,var6.intensity,var26||leftLocked);
               }
            }
         }
      }
   }

   static void endPose(PlayerModel<?> var0) {
      if (poseActive && var0 != null) {
         poseActive = false;
         restoreAllBones(var0, SAVED_BONES);
      }
   }

   static float[] previewEvaluateJem(
      OpenAnimations.JemProgram var0,
      float[] var1,
      double var2,
      float var4,
      float var5,
      double var6,
      int var8,
      boolean var9,
      boolean var10,
      boolean var11,
      boolean var12,
      float var13
   ) {
      float[] var14 = new float[108];
      System.arraycopy(var1, 0, var14, 0, Math.min(var1.length, var14.length));
      OpenAnimations.EvalContext var15 = new OpenAnimations.EvalContext();
      var15.load(
         var14,
         var14[4] * (float) (180.0 / Math.PI),
         var14[3] * (float) (180.0 / Math.PI),
         var2,
         var8,
         0.0,
         64.0,
         0.0,
         var6,
         var4,
         var5,
         false,
         false,
         false,
         var10,
         var9,
         0.0F,
         var11,
         false
      );
      var0.execute(var15);
      float[] var16 = ArraysCopy(var14);
      var15.applyToArray(var16, var14, false, var13, var12);
      return var16;
   }

   static float[] previewEvaluateBedrock(
      OpenAnimations.BedrockClip var0, float[] var1, float var2, float var3, float var4, boolean var5, float var6, boolean var7
   ) {
      float[] var8 = new float[108];
      System.arraycopy(var1, 0, var8, 0, Math.min(var1.length, var8.length));
      OpenAnimations.EvalContext var9 = new OpenAnimations.EvalContext();
      float[] var10 = new float[3];
      var0.applyToArray(var8, var9, var10, var2, var3, var4, false, false, false, var5, var6, var7);
      return var8;
   }

   private static float[] ArraysCopy(float[] var0) {
      float[] var1 = new float[var0.length];
      System.arraycopy(var0, 0, var1, 0, var0.length);
      return var1;
   }

   private static boolean isSlim(PlayerModel<?> m){return m!=null&&Slim.read(m);}
   private static final class Slim {
      private static final java.lang.reflect.Field field=resolve();
      private static java.lang.reflect.Field resolve(){
         try{var f=PlayerModel.class.getDeclaredField("slim");f.setAccessible(true);return f;}catch(Exception ex){return null;}
      }
      static boolean read(PlayerModel<?> m){try{return field!=null&&field.getBoolean(m);}catch(Exception ex){return false;}}
   }

   private static String resolveStateName(
      float var0,
      float var1,
      boolean var2,
      boolean var3,
      boolean var4,
      boolean var5,
      boolean var6,
      boolean var7,
      boolean var8,
      boolean var9,
      boolean var10,
      float var11
   ) {
      if (var3) {
         return "sleep";
      } else if (var4) {
         return "ride";
      } else if (var2) {
         return "sit";
      } else if (var10) {
         return "gun_reload";
      } else if (var9) {
         return "gun_aim";
      } else if (var11 > 0.01F && !var8) {
         return "melee";
      } else if (var5) {
         return "swim";
      } else if (var6) {
         return "crouch";
      } else if (var7 && var0 > 0.15F) {
         return "panic";
      } else if (var8 && var0 < 0.12F) {
         return "gun_hold";
      } else if (var1 > 0.35F) {
         return "run";
      } else {
         return var0 > 0.12F ? "walk" : "idle";
      }
   }

   private static OpenAnimations.BedrockClip resolveClip(OpenAnimations.CompiledBundle var0, Emitter var1, int var2, String var3) {
      if (var1 != null && !var0.packStates.isEmpty()) {
         OpenAnimations.BedrockClip var4 = var1.id == null ? null : lookupFromMap(var0, var0.packStates.get(var1.id), var3);
         if (var4 != null) {
            return var4;
         }

         MobWeight var5 = CrowdRoster.pick(var1, var2);
         if (var5 != null && var5.id != null) {
            var4 = lookupFromMap(var0, var0.packStates.get(var5.id), var3);
            if (var4 != null) {
               return var4;
            }
         }
      }

      return lookupFromMap(var0, var0.states, var3);
   }

   private static OpenAnimations.BedrockClip lookupFromMap(OpenAnimations.CompiledBundle var0, Map<String, String> var1, String var2) {
      if (var1 != null && !var1.isEmpty()) {
         String var3 = (String)var1.get(var2);
         if (var3 == null && "panic".equals(var2)) {
            var3 = (String)var1.get("run");
         }

         if(var3==null&&("run".equals(var2)||"panic".equals(var2))){
            var3 = (String)var1.get("sprint");
         }

         if (var3 == null && "gun_hold".equals(var2)) {
            var3 = (String)var1.get("idle");
         }

         return var3 == null ? null : var0.clips.get(var3);
      } else {
         return null;
      }
   }

   private static void saveAllBones(PlayerModel<?> var0, float[] var1) {
      saveBone(var0.head, var1, 0);
      saveBone(var0.body, var1, 9);
      saveBone(var0.leftArm, var1, 18);
      saveBone(var0.rightArm, var1, 27);
      saveBone(var0.leftLeg, var1, 36);
      saveBone(var0.rightLeg, var1, 45);
      saveBone(var0.hat, var1, 54);
      saveBone(var0.jacket, var1, 63);
      saveBone(var0.leftSleeve, var1, 72);
      saveBone(var0.rightSleeve, var1, 81);
      saveBone(var0.leftPants, var1, 90);
      saveBone(var0.rightPants, var1, 99);
   }

   private static void restoreAllBones(PlayerModel<?> var0, float[] var1) {
      restoreBone(var0.head, var1, 0);
      restoreBone(var0.body, var1, 9);
      restoreBone(var0.leftArm, var1, 18);
      restoreBone(var0.rightArm, var1, 27);
      restoreBone(var0.leftLeg, var1, 36);
      restoreBone(var0.rightLeg, var1, 45);
      restoreBone(var0.hat, var1, 54);
      restoreBone(var0.jacket, var1, 63);
      restoreBone(var0.leftSleeve, var1, 72);
      restoreBone(var0.rightSleeve, var1, 81);
      restoreBone(var0.leftPants, var1, 90);
      restoreBone(var0.rightPants, var1, 99);
   }

   private static void saveBone(ModelPart var0, float[] var1, int var2) {
      var1[var2] = var0.x;
      var1[var2 + 1] = var0.y;
      var1[var2 + 2] = var0.z;
      var1[var2 + 3] = var0.xRot;
      var1[var2 + 4] = var0.yRot;
      var1[var2 + 5] = var0.zRot;
      var1[var2 + 6] = var0.xScale;
      var1[var2 + 7] = var0.yScale;
      var1[var2 + 8] = var0.zScale;
   }

   private static void restoreBone(ModelPart var0, float[] var1, int var2) {
      var0.x = var1[var2];
      var0.y = var1[var2 + 1];
      var0.z = var1[var2 + 2];
      var0.xRot = var1[var2 + 3];
      var0.yRot = var1[var2 + 4];
      var0.zRot = var1[var2 + 5];
      var0.xScale = var1[var2 + 6];
      var0.yScale = var1[var2 + 7];
      var0.zScale = var1[var2 + 8];
   }

   private static void syncOuterLayers(PlayerModel<?> var0) {
      var0.hat.copyFrom(var0.head);
      var0.jacket.copyFrom(var0.body);
      var0.leftSleeve.copyFrom(var0.leftArm);
      var0.rightSleeve.copyFrom(var0.rightArm);
      var0.leftPants.copyFrom(var0.leftLeg);
      var0.rightPants.copyFrom(var0.rightLeg);
   }

   private static ModelPart bonePart(PlayerModel<?> var0, int var1) {
      return switch (var1) {
         case 0 -> var0.head;
         case 1 -> var0.body;
         case 2 -> var0.leftArm;
         case 3 -> var0.rightArm;
         case 4 -> var0.leftLeg;
         case 5 -> var0.rightLeg;
         case 6 -> var0.hat;
         case 7 -> var0.jacket;
         case 8 -> var0.leftSleeve;
         case 9 -> var0.rightSleeve;
         case 10 -> var0.leftPants;
         case 11 -> var0.rightPants;
         default -> null;
      };
   }

   static int mapBoneName(String var0) {
      if (var0 == null) {
         return -1;
      } else {
         String var1 = var0.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "");

         return switch (var1) {
            case "head" -> 0;
            case "headwear", "hat" -> 6;
            case "body", "torso", "chest", "waist" -> 1;
            case "jacket" -> 7;
            case "leftarm", "larm", "armleft", "arml" -> 2;
            case "leftsleeve" -> 8;
            case "rightarm", "rarm", "armright", "armr" -> 3;
            case "rightsleeve" -> 9;
            case "leftleg", "lleg", "legleft", "legl" -> 4;
            case "leftpants" -> 10;
            case "rightleg", "rleg", "legright", "legr" -> 5;
            case "rightpants" -> 11;
            case "root" -> 12;
            default -> -1;
         };
      }
   }

   static OpenAnimations.JemProgram parseJem(JsonElement var0) {
      if (var0 != null && var0.isJsonObject()) {
         JsonObject var1 = var0.getAsJsonObject();
         ArrayList var2 = new ArrayList();
         collectJemAnims(var1, var2);
         if (var1.has("models") && var1.get("models").isJsonArray()) {
            for (JsonElement var4 : var1.getAsJsonArray("models")) {
               if (var4.isJsonObject()) {
                  collectJemAnims(var4.getAsJsonObject(), var2);
               }
            }
         }

         if (var2.stream().noneMatch(x -> ((JemAssign)x).bone >= 0)) return null;
         return new OpenAnimations.JemProgram(List.copyOf(var2));
      } else {
         return null;
      }
   }

   private static void collectJemAnims(JsonObject var0, List<OpenAnimations.JemAssign> var1) {
      collectJemAnims(var0,var1,0);
   }
   private static final java.util.regex.Pattern THIS_BONE=java.util.regex.Pattern.compile("(?i)\\bthis\\.");
   private static void collectJemAnims(JsonObject var0,List<JemAssign> var1,int depth){
      if(depth>32)return;
      String current="";
      for(String key:List.of("part","id"))if(var0.has(key)&&var0.get(key).isJsonPrimitive()){
         String n=var0.get(key).getAsString();if(mapBoneName(n)>=0){current=n;break;}
      }
      if (var0.has("animations") && var0.get("animations").isJsonArray()) {
         for (JsonElement var3 : var0.getAsJsonArray("animations")) {
            if (var3.isJsonObject()) {
               for (Entry var5 : var3.getAsJsonObject().entrySet()) {
                  String var6 = (String)var5.getKey();
                  if (var6 != null && ((JsonElement)var5.getValue()).isJsonPrimitive()) {
                     String var7 = ((JsonElement)var5.getValue()).getAsString();
                  if(current.isEmpty()){
                     if(THIS_BONE.matcher(var6).find() || THIS_BONE.matcher(var7).find())continue;
                  }else{
                     var7=THIS_BONE.matcher(var7).replaceAll(current+".");
                     var6=THIS_BONE.matcher(var6).replaceAll(current+".");
                  }
                  Expr var8;
                  try { var8=ExprParser.parse(var7,false); } catch (IllegalArgumentException malformed) {continue;}
                     if (var8 != null) {
                        String var9 = var6.trim().toLowerCase(Locale.ROOT);
                        if (!var9.startsWith("var.") && !var9.startsWith("varb.")) {
                           int var10 = var9.indexOf(46);
                           if (var10 > 0) {
                              int var11 = mapBoneName(var9.substring(0, var10));
                              int var12 = mapJemProp(var9.substring(var10 + 1));
                              if (var11 >= 0 && var11 < 12 && var12 >= 0) {
                                 var1.add(new OpenAnimations.JemAssign(-1, var11, var12, var8));
                              }
                           }
                        } else {
                           var1.add(new OpenAnimations.JemAssign(variable(var9), -1, -1, var8));
                        }
                     }
                  }
               }
            }
         }
      }
      if(var0.has("submodels")&&var0.get("submodels").isJsonArray())
         for(JsonElement sub:var0.getAsJsonArray("submodels"))if(sub.isJsonObject())collectJemAnims(sub.getAsJsonObject(),var1,depth+1);
   }

   private static int mapJemProp(String var0) {
      return switch (var0) {
         case "tx" -> 0;
         case "ty" -> 1;
         case "tz" -> 2;
         case "rx" -> 3;
         case "ry" -> 4;
         case "rz" -> 5;
         case "sx" -> 6;
         case "sy" -> 7;
         case "sz" -> 8;
         default -> -1;
      };
   }

   static void parseBedrockFile(JsonElement var0, Map<String, OpenAnimations.BedrockClip> var1, Map<String, String> var2) {
      if (var0 != null && var0.isJsonObject()) {
         JsonObject var3 = var0.getAsJsonObject();
         if (var3.has("animations") && var3.get("animations").isJsonObject()) {
            for (Entry var5 : var3.getAsJsonObject("animations").entrySet()) {
               String var6 = (String)var5.getKey();
               if (var6 != null && ((JsonElement)var5.getValue()).isJsonObject()) {
                  JsonObject var7 = ((JsonElement)var5.getValue()).getAsJsonObject();
                  if (var7.has("bones") && var7.get("bones").isJsonObject()) {
                        String mode=var7.has("loop")&&var7.get("loop").isJsonPrimitive()?var7.get("loop").getAsString():"false";
                        Loop var8="true".equalsIgnoreCase(mode)?Loop.LOOP:"hold_on_last_frame".equalsIgnoreCase(mode)?Loop.HOLD_ON_LAST_FRAME:Loop.ONCE;
                     float var9 = var7.has("animation_length") && var7.get("animation_length").isJsonPrimitive()
                        ? var7.get("animation_length").getAsFloat()
                        : 0.0F;
                     ArrayList var10 = new ArrayList();
                     float var11 = var9;

                     for (Entry var13 : var7.getAsJsonObject("bones").entrySet()) {
                        int var14 = mapBoneName((String)var13.getKey());
                        if (var14 >= 0 && ((JsonElement)var13.getValue()).isJsonObject()) {
                           JsonObject var15 = ((JsonElement)var13.getValue()).getAsJsonObject();
                           OpenAnimations.Channel var16 = parseChannel(var15.get("rotation"), 0.0F);
                           OpenAnimations.Channel var17 = parseChannel(var15.get("position"), 0.0F);
                           OpenAnimations.Channel var18 = parseChannel(var15.get("scale"), 1.0F);
                           if (var16 != null || var17 != null || var18 != null) {
                              if (var16 != null && var16.times.length > 0) {
                                 var11 = Math.max(var11, var16.times[var16.times.length - 1]);
                              }

                              if (var17 != null && var17.times.length > 0) {
                                 var11 = Math.max(var11, var17.times[var17.times.length - 1]);
                              }

                              if (var18 != null && var18.times.length > 0) {
                                 var11 = Math.max(var11, var18.times[var18.times.length - 1]);
                              }

                              var10.add(new OpenAnimations.BoneTrack(var14, var16, var17, var18));
                           }
                        }
                     }

                     if (!var10.isEmpty()) {
                        if(!Float.isFinite(var11)||var11<=0)var11=1;
                        OpenAnimations.BedrockClip var19 = new OpenAnimations.BedrockClip(var6, var8, var11, List.copyOf(var10));
                        var1.put(var6, var19);
                        autoBindState(var6, var2);
                     }
                  }
               }
            }
         }
      }
   }

   private static void autoBindState(String var0, Map<String, String> var1) {
      String var2 = var0.toLowerCase(Locale.ROOT);
      String alias = switch (var2) {
         case "slow_forward", "walking" -> "walk";
         case "normal_forward", "running", "punchy_moves_sprint" -> "run";
         case "swimming", "swiming" -> "swim";
         case "attack_1", "sword_swing" -> "melee";
         default -> null;
      };
      if (alias != null) {var1.putIfAbsent(alias,var0);return;}
      String[] var3 = new String[]{
         "gun_reload",
         "gun_aim",
         "gun_hold",
         "idle",
         "walk",
         "run",
         "sprint",
         "swim",
         "sit",
         "sleep",
         "ride",
         "crouch",
         "sneak",
         "panic",
         "flee",
         "melee",
         "attack"
      };

      for (String var7 : var3) {
         if (var2.equals(var7) || var2.endsWith("." + var7) || var2.endsWith("_" + var7) || var2.endsWith("/" + var7)) {
            String var8 = switch (var7) {
               case "sprint" -> "run";
               case "sneak" -> "crouch";
               case "flee" -> "panic";
               case "attack" -> "melee";
               default -> var7;
            };
            var1.putIfAbsent(var8, var0);
            return;
         }
      }
   }

   private static OpenAnimations.Channel parseChannel(JsonElement var0, float var1) {
      if (var0 == null || var0.isJsonNull()) {
         return null;
      } else if (var0.isJsonArray() || var0.isJsonPrimitive()) {
         OpenAnimations.Expr[] var12 = parseVec3Expr(var0, var1);
         return new OpenAnimations.Channel(new float[]{0.0F}, new OpenAnimations.Expr[][]{var12}, new boolean[]{false});
      } else if (!var0.isJsonObject()) {
         return null;
      } else {
         JsonObject var2 = var0.getAsJsonObject();
         if (var2.has("vector")) {
            OpenAnimations.Expr[] var13 = parseVec3Expr(var2.get("vector"), var1);
            return new OpenAnimations.Channel(new float[]{0.0F}, new OpenAnimations.Expr[][]{var13}, new boolean[]{false});
         } else {
            TreeMap<Float,KeyFrameTmp> var3 = new TreeMap<>();

            for (Entry var5 : var2.entrySet()) {
               try {
                  float var6 = Float.parseFloat(((String)var5.getKey()).trim());
                  if(!Float.isFinite(var6)||var6<0)continue;
                  JsonElement var7 = (JsonElement)var5.getValue();
                  JsonElement pre=null;
                  boolean var8 = false;
                  if (var7.isJsonObject()) {
                     JsonObject var9 = var7.getAsJsonObject();
                     pre=var9.get("pre");
                     if (var9.has("lerp_mode") && var9.get("lerp_mode").isJsonPrimitive() && "catmullrom".equalsIgnoreCase(var9.get("lerp_mode").getAsString())) {
                        var8 = true;
                     }

                     var7 = var9.has("post") ? var9.get("post") : (var9.has("vector") ? var9.get("vector") : var9.get("pre"));
                  }

                  var post=parseVec3Expr(var7,var1);
                  var3.put(var6,new KeyFrameTmp(post,var8,pre==null?post:parseVec3Expr(pre,var1)));
               } catch (NumberFormatException var11) {
               }
            }

            if (var3.isEmpty()) {
               return null;
            } else {
               int var14 = var3.size();
               float[] var15 = new float[var14];
               OpenAnimations.Expr[][] var16 = new OpenAnimations.Expr[var14][];
               boolean[] var17 = new boolean[var14];
               Expr[][] before=new Expr[var14][];
               int var18 = 0;

               for (Entry var10 : var3.entrySet()) {
                  var15[var18] = (Float)var10.getKey();
                  var16[var18] = ((OpenAnimations.KeyFrameTmp)var10.getValue()).vec;
                  var17[var18] = ((OpenAnimations.KeyFrameTmp)var10.getValue()).catmull;
                  before[var18]=((KeyFrameTmp)var10.getValue()).pre;
                  var18++;
               }

               Channel out=new Channel(var15,var16,var17);out.pre=before;return out;
            }
         }
      }
   }

   private static OpenAnimations.Expr[] parseVec3Expr(JsonElement var0, float var1) {
      OpenAnimations.Expr[] var2 = new OpenAnimations.Expr[]{
         new OpenAnimations.ConstExpr((double)var1), new OpenAnimations.ConstExpr((double)var1), new OpenAnimations.ConstExpr((double)var1)
      };
      if (var0 == null) {
         return var2;
      } else if (var0.isJsonPrimitive()) {
         OpenAnimations.Expr var5 = parseScalarMolang(var0, var1);
         var2[0] = var2[1] = var2[2] = var5;
         return var2;
      } else {
         if (var0.isJsonArray()) {
            JsonArray var3 = var0.getAsJsonArray();

            for (int var4 = 0; var4 < Math.min(3, var3.size()); var4++) {
               var2[var4] = parseScalarMolang(var3.get(var4), var1);
            }
         }

         return var2;
      }
   }

   private static OpenAnimations.Expr parseScalarMolang(JsonElement var0, float var1) {
      if (var0 != null && var0.isJsonPrimitive()) {
         JsonPrimitive var2 = var0.getAsJsonPrimitive();
         if (var2.isNumber()) {
            double n=var2.getAsDouble();return new ConstExpr(Double.isFinite(n)?n:var1);
         } else {
            OpenAnimations.Expr var3;
            try {var3 = OpenAnimations.ExprParser.parse(var2.getAsString(), true);}
            catch (IllegalArgumentException malformed) {return new ConstExpr(var1);}
            return (OpenAnimations.Expr)(var3 != null ? var3 : new OpenAnimations.ConstExpr((double)var1));
         }
      } else {
         return new OpenAnimations.ConstExpr((double)var1);
      }
   }

   private static double seededRandom(double var0) {
      long var2 = Double.doubleToRawLongBits(var0 == 0.0 ? 0.0 : var0) + -7046029254386353131L;
      var2 = (var2 ^ var2 >>> 30) * -4658895280553007687L;
      var2 = (var2 ^ var2 >>> 27) * -7723592293110705685L;
      var2 ^= var2 >>> 31;
      return (var2 >>> 11) * 1.110223E-16F;
   }

   private static double wrapRad(double var0) {
      if (!Double.isFinite(var0)) {
         return 0.0;
      } else {
         double var2 = Math.PI * 2;
         return ((var0 + Math.PI) % var2 + var2) % var2 - Math.PI;
      }
   }

   enum Loop {ONCE,LOOP,HOLD_ON_LAST_FRAME}
   static final class BedrockClip {
      final boolean usesMolang;
      final String name;
      final Loop loop;
      final float length;
      boolean punchy;
      final List<OpenAnimations.BoneTrack> tracks;

      BedrockClip(String var1, Loop var2, float var3, List<OpenAnimations.BoneTrack> var4) {
         this.name = var1;
         this.loop = var2;
         this.length = var3;
         this.tracks=var4;
         this.usesMolang=var4.stream().anyMatch(t->dynamic(t.rotation)||dynamic(t.scale)||dynamic(t.position));
      }
      private static boolean dynamic(Channel chan) {
         if(chan==null)return false;
         for(Expr[] row:chan.values)for(Expr e:row)if(!(e instanceof ConstExpr))return true;
         for(Expr[] row:chan.pre)for(Expr e:row)if(!(e instanceof ConstExpr))return true;
         return false;
      }

      void apply(
         PlayerModel<?> var1,
         PoseStack var2,
         float var3,
         float var4,
         float var5,
         boolean var6,
         boolean var7,
         boolean var8,
         boolean var9,
         float var10,
         boolean var11
      ) {
         if (var9) {
            var10 = Math.clamp(var10,0F,1F);
            for (BoneTrack track:tracks) if (track.bone==B_BODY && track.rotation!=null) {
               resetShoulders(var1);
               break;
            }
         }
         float var12 = this.length > 1.0E-4F ? (this.loop==Loop.LOOP ? (var3 % this.length + this.length) % this.length : Math.min(var3, this.length)) : var3;
         OpenAnimations.JEM_CTX.animTime = var12;
         OpenAnimations.JEM_CTX.limbSpeed = var4;
         OpenAnimations.JEM_CTX.isSprinting = var5 > 0.35F ? 1.0 : 0.0;
         OpenAnimations.JEM_CTX.isSneaking = var6 ? 1.0 : 0.0;
         OpenAnimations.JEM_CTX.isInWater = var7 ? 1.0 : 0.0;
         OpenAnimations.JEM_CTX.isSwimming = var7 && var4 > 0.12F ? 1.0 : 0.0;
         OpenAnimations.JEM_CTX.isRiding = var8 ? 1.0 : 0.0;
         
         int var14 = 0;

         for (int var15 = this.tracks.size(); var14 < var15; var14++) {
            OpenAnimations.BoneTrack var16 = this.tracks.get(var14);
            if(!var11||!protectedBone(var16.bone)){
               if (var16.bone == 12) {
                  if (var2==null) continue;
                  if (var16.position!=null) {
                     var16.position.sample(var12,JEM_CTX,OUT_VEC);
                     var2.translate(OUT_VEC[0]/16.0*var10,-OUT_VEC[1]/16.0*var10,OUT_VEC[2]/16.0*var10);
                  }
                  if (var16.rotation!=null || var16.scale!=null) {
                     var2.translate(0,1.501F,0);
                     if (var16.rotation!=null) {
                        var16.rotation.sample(var12,JEM_CTX,OUT_VEC);
                        var2.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(OUT_VEC[2]*var10));
                        var2.mulPose(com.mojang.math.Axis.YP.rotationDegrees(OUT_VEC[1]*var10));
                        var2.mulPose(com.mojang.math.Axis.XP.rotationDegrees(OUT_VEC[0]*var10));
                     }
                     if (var16.scale!=null) {
                        var16.scale.sample(var12,JEM_CTX,OUT_VEC);
                        var2.scale(Math.clamp(1+(OUT_VEC[0]-1)*var10,.25f,2.5f),Math.clamp(1+(OUT_VEC[1]-1)*var10,.25f,2.5f),Math.clamp(1+(OUT_VEC[2]-1)*var10,.25f,2.5f));
                     }
                     var2.translate(0,-1.501F,0);
                  }
               } else {
                  if (var16.bone >= 6) {
                     outerMask |= 1 << var16.bone;
                  }

                  ModelPart var17 = OpenAnimations.bonePart(var1, var16.bone);
                  if (var17 != null) {
                     if (var16.rotation != null) {
                        var16.rotation.sample(var12, OpenAnimations.JEM_CTX, OpenAnimations.OUT_VEC);
                        float var18 = OpenAnimations.OUT_VEC[0] * (float) (Math.PI / 180.0) * var10;
                        float var19 = OpenAnimations.OUT_VEC[1] * (float) (Math.PI / 180.0) * var10;
                        float var20 = OpenAnimations.OUT_VEC[2] * (float) (Math.PI / 180.0) * var10;
                        if (var9) {
                           int offset=var16.bone*9+3;
                           var17.xRot=BASE_BONES[offset]*(1-var10)+var18;
                           var17.yRot=BASE_BONES[offset+1]*(1-var10)+var19;
                           var17.zRot=BASE_BONES[offset+2]*(1-var10)+var20;
                           
                        } else {
                           var17.xRot += var18;
                           var17.yRot += var19;
                           var17.zRot += var20;
                        }
                     }

                     if (var16.position != null) {
                        var16.position.sample(var12, OpenAnimations.JEM_CTX, OpenAnimations.OUT_VEC);
                        var17.x = var17.x + OpenAnimations.OUT_VEC[0] * var10;
                        var17.y = var17.y - OpenAnimations.OUT_VEC[1] * var10;
                        var17.z = var17.z + OpenAnimations.OUT_VEC[2] * var10;
                     }

                     if (var16.scale != null) {
                        var16.scale.sample(var12, OpenAnimations.JEM_CTX, OpenAnimations.OUT_VEC);
                        var17.xScale = Math.clamp(1.0F + (OpenAnimations.OUT_VEC[0] - 1.0F) * var10, 0.25F, 2.5F);
                        var17.yScale = Math.clamp(1.0F + (OpenAnimations.OUT_VEC[1] - 1.0F) * var10, 0.25F, 2.5F);
                        var17.zScale = Math.clamp(1.0F + (OpenAnimations.OUT_VEC[2] - 1.0F) * var10, 0.25F, 2.5F);
                     }
                  }
               }
            }
         }

         followBase(var1);
      }

      void applyToArray(
         float[] var1,
         OpenAnimations.EvalContext var2,
         float[] var3,
         float var4,
         float var5,
         float var6,
         boolean var7,
         boolean var8,
         boolean var9,
         boolean var10,
         float var11,
         boolean var12
      ) {
         if(loop==Loop.ONCE&&var4>length)return;
         if(var10)var11=Math.clamp(var11,0F,1F);
         if(usesMolang)var2.load(var1,var1[4]*RAD_TO_DEG,var1[3]*RAD_TO_DEG,var4,0,0,0,0,var4,var5,var6,false,false,var9,var8,var7,0,false,false);
         float var13 = this.length > 1.0E-4F ? (this.loop==Loop.LOOP ? (var4 % this.length + this.length) % this.length : Math.min(var4, this.length)) : var4;
         var2.animTime = var13;
         var2.age = var4 * 20.0;
         var2.limbSpeed = var5;
         var2.isSprinting = var6 > 0.35F ? 1.0 : 0.0;
         var2.isSneaking = var7 ? 1.0 : 0.0;
         var2.isInWater = var8 ? 1.0 : 0.0;
         var2.isSwimming = var8 && var5 > 0.12F ? 1.0 : 0.0;
         var2.isRiding = var9 ? 1.0 : 0.0;
         boolean var14 = false;
         int var15 = 0;

         for (int var16 = this.tracks.size(); var15 < var16; var15++) {
            OpenAnimations.BoneTrack var17 = this.tracks.get(var15);
            if ((!var12 || var17.bone != 2 && var17.bone != 3 && var17.bone != 8 && var17.bone != 9) && var17.bone >= 0 && var17.bone < 12) {
               if (var17.bone >= 6) {
                  var14 = true;
               }

               int var18 = var17.bone * 9;
               if (var17.rotation != null) {
                  var17.rotation.sample(var13, var2, var3);
                  float var19 = var3[0] * (float) (Math.PI / 180.0) * var11;
                  float var20 = var3[1] * (float) (Math.PI / 180.0) * var11;
                  float var21 = var3[2] * (float) (Math.PI / 180.0) * var11;
                  if (var10) {
                  var1[var18+3]=var1[var18+3]*(1-var11)+var19;
                  var1[var18+4]=var1[var18+4]*(1-var11)+var20;
                  var1[var18+5]=var1[var18+5]*(1-var11)+var21;
                  } else {
                     var1[var18 + 3] = var1[var18 + 3] + var19;
                     var1[var18 + 4] = var1[var18 + 4] + var20;
                     var1[var18 + 5] = var1[var18 + 5] + var21;
                  }
               }

               if (var17.position != null) {
                  var17.position.sample(var13, var2, var3);
                  var1[var18] += var3[0] * var11;
                  var1[var18 + 1] = var1[var18 + 1] - var3[1] * var11;
                  var1[var18 + 2] = var1[var18 + 2] + var3[2] * var11;
               }

               if (var17.scale != null) {
                  var17.scale.sample(var13, var2, var3);
                  var1[var18 + 6] = Math.clamp(1.0F + (var3[0] - 1.0F) * var11, 0.25F, 2.5F);
                  var1[var18 + 7] = Math.clamp(1.0F + (var3[1] - 1.0F) * var11, 0.25F, 2.5F);
                  var1[var18 + 8] = Math.clamp(1.0F + (var3[2] - 1.0F) * var11, 0.25F, 2.5F);
               }
            }
         }

         if (!var14) {
            System.arraycopy(var1, 0, var1, 54, 54);
         }
      }
   }

   private record BoneTrack(int bone, OpenAnimations.Channel rotation, OpenAnimations.Channel position, OpenAnimations.Channel scale) {
   }

   private static final class Channel {
      final float[] times;
      final OpenAnimations.Expr[][] values;
      final boolean[] catmull;
      Expr[][] pre;

      Channel(float[] var1, OpenAnimations.Expr[][] var2, boolean[] var3) {
         this.times = var1;
         this.values=this.pre=var2;
         this.catmull = var3;
      }

      void sample(float var1, OpenAnimations.EvalContext var2, float[] var3) {
         if (!Float.isFinite(var1) || var1 == 0.0F) var1=0.0F;
         int var4 = this.times.length;
         if (var4 == 0) {
            var3[0] = var3[1] = var3[2] = 0.0F;
         }else if(var1<this.times[0]){
            evalVec(pre[0],var2,var3);
         }else if(var4==1){
            evalVec(values[0],var2,var3);
         } else if (var1 >= this.times[var4 - 1]) {
            evalVec(this.values[var4 - 1], var2, var3);
         } else {
            int pos=java.util.Arrays.binarySearch(this.times,var1);
            if(pos>=0){evalVec(values[pos],var2,var3);return;}
            int var5=Math.clamp(-pos-2,0,var4-2);
            float var6 = this.times[var5];
            float var7 = this.times[var5 + 1];
            float var8 = var7 > var6 ? (var1 - var6) / (var7 - var6) : 0.0F;
            float[] var9=var2.tmpA,var10=var2.tmpB;
            evalVec(values[var5],var2,var9);evalVec(pre[var5+1],var2,var10);
            if (this.catmull[var5] && var4 >= 3) {
               float[] var14=var2.tmpC,var12=var2.tmpD;
               evalVec(this.values[Math.max(0, var5 - 1)], var2, var14);
               evalVec(this.values[Math.min(var4 - 1, var5 + 2)], var2, var12);

               for (int var13 = 0; var13 < 3; var13++) {
                  var3[var13] = catmullRom(var14[var13], var9[var13], var10[var13], var12[var13], var8);
               }
            } else {
               for (int var11 = 0; var11 < 3; var11++) {
                  var3[var11] = var9[var11] + (var10[var11] - var9[var11]) * var8;
               }
            }
         }
      }

      private static void evalVec(OpenAnimations.Expr[] var0, OpenAnimations.EvalContext var1, float[] var2) {
         for (int var3 = 0; var3 < 3; var3++) {
            double var4 = var0[var3] != null ? var0[var3].eval(var1) : 0.0;
            var2[var3] = Double.isFinite(var4) ? (float)var4 : 0.0F;
         }
      }

      private static float catmullRom(float var0, float var1, float var2, float var3, float var4) {
         float var5 = var4 * var4;
         float var6 = var5 * var4;
         return 0.5F
            * (
               2.0F * var1
                  + (-var0 + var2) * var4
                  + (2.0F * var0 - 5.0F * var1 + 4.0F * var2 - var3) * var5
                  + (-var0 + 3.0F * var1 - 3.0F * var2 + var3) * var6
            );
      }
   }

   private static final class ClientLoader {
      static void register(IEventBus var0) {
         loadConfigFrom(configPath(),true);
         var0.addListener((net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent event) -> event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener)OpenAnimations::reloadFromResources));
      }
   }

   private record CompiledBundle(
      List<OpenAnimations.JemProgram> jemWide,
      List<OpenAnimations.JemProgram> jemSlim,
      Map<String, OpenAnimations.BedrockClip> clips,
      Map<String, String> states,
      Map<String, Map<String, String>> packStates,
      boolean replace,
      float intensity,
      boolean respectCombatAndProps
   ) {
      static final OpenAnimations.CompiledBundle EMPTY = new OpenAnimations.CompiledBundle(
         List.of(), List.of(), Map.of(), Map.of(), Map.of(), false, 1.0F, true
      );

      boolean isEmpty() {
         return this.jemWide.isEmpty() && this.jemSlim.isEmpty() && this.clips.isEmpty();
      }
   }

   static final class ConfigData {
      boolean enabled = true;
      boolean loadResourcePackJem = true;
      boolean loadResourcePackKeyframes = true;
      boolean autoDetectPlayerPacks = true;
      String blendMode = "overlay";
      float intensity = 1.0F;
      boolean respectCombatAndProps = true;
      List<String> extraJemPaths = new ArrayList<>();
      List<String> extraKeyframePaths = new ArrayList<>();
      List<String> blacklistNamespaces = new ArrayList<>();
      Map<String, String> states = new LinkedHashMap<>();
      Map<String, Map<String, String>> packs = new LinkedHashMap<>();

      static OpenAnimations.ConfigData createDefault() {
         OpenAnimations.ConfigData var0 = new OpenAnimations.ConfigData();
         var0.states.put("_comment", "Optional state bindings: idle, walk, run, swim, sit, sleep, ride, crouch, panic, melee, gun_hold, gun_aim, gun_reload");
         return var0;
      }
   }

   private record ConstExpr(double val) implements OpenAnimations.Expr {
      @Override
      public double eval(OpenAnimations.EvalContext var1) {
         return this.val;
      }
   }

   private static final Map<String,Integer> slots=new HashMap<>();
   private static synchronized int variable(String name){
      name=name.toLowerCase(Locale.ROOT);
      if(name.startsWith("temp."))name="t."+name.substring(5);
      if(name.startsWith("variable."))name="v."+name.substring(9);
      Integer old=slots.get(name);if(old!=null)return old;
      if(slots.size()>=4096)throw new IllegalArgumentException("variable limit");
      int id=slots.size();slots.put(name,id);return id;
   }
   static final class EvalContext {
      final float[] tmpA=new float[3],tmpB=new float[3],tmpC=new float[3],tmpD=new float[3];
      double lifeTime;
      final float[] bones = new float[108];
      final boolean[] touched = new boolean[108];
      final double[] variables=new double[4096];
      int used;
      void clearVars(){Arrays.fill(variables,0,used,0);used=0;}
      double set(int i,double value){used=Math.max(used,i+1);return variables[i]=Double.isFinite(value)?value:0;}
      double limbSwing;
      double limbSpeed;
      double age;
      double animTime;
      double headYawDeg;
      double headPitchDeg;
      double swingProgress;
      double id;
      double posX;
      double posY;
      double posZ;
      double isRiding;
      double isSitting;
      double isSprinting;
      double isInWater;
      double isSwimming;
      double isSneaking;
      double isChild;
      double isHurt;
      double hurtTime;
      double isOnGround;

      void load(
         float[] var1,
         double var2,
         double var4,
         double var6,
         int var8,
         double var9,
         double var11,
         double var13,
         double var15,
         float var17,
         float var18,
         boolean var19,
         boolean var20,
         boolean var21,
         boolean var22,
         boolean var23,
         float var24,
         boolean var25,
         boolean var26
      ) {
         System.arraycopy(var1, 0, this.bones, 0, this.bones.length);
         Arrays.fill(this.touched, false);
         this.clearVars();lifeTime=var15;
         this.limbSwing = (var6 + (Math.PI / 2)) / 0.6662;
         this.limbSpeed = var17;
         this.animTime = var15;
         this.age = var15 * 20.0;
         this.headYawDeg = var2;
         this.headPitchDeg = var4;
         this.swingProgress = var24;
         this.id = var8;
         this.posX = var9;
         this.posY = var11;
         this.posZ = var13;
         this.isRiding = var21 ? 1.0 : 0.0;
         this.isSitting = !var19 && !var20 ? 0.0 : 1.0;
         this.isSprinting = var18 > 0.35F ? 1.0 : 0.0;
         this.isInWater = var22 ? 1.0 : 0.0;
         this.isSwimming = var22 && var17 > 0.12F ? 1.0 : 0.0;
         this.isSneaking = var23 ? 1.0 : 0.0;
         this.isChild = var26 ? 1.0 : 0.0;
         this.isHurt = var25 ? 1.0 : 0.0;
         this.hurtTime = var25 ? 6.0 : 0.0;
         this.isOnGround = var22 ? 0.0 : 1.0;
      }

      double resolve(String string) {
            return switch (string) {
                case "pi", "math.pi" -> Math.PI;
                case "true" -> 1.0;
                case "false" -> 0.0;
                case "limb_swing", "query.modified_distance_moved", "q.modified_distance_moved" -> this.limbSwing;
                case "limb_speed", "query.modified_move_speed", "q.modified_move_speed", "query.ground_speed", "q.ground_speed" -> this.limbSpeed;
                case "age", "time" -> this.age;
            case "query.anim_time","q.anim_time" -> this.animTime;
            case "query.life_time","q.life_time" -> this.lifeTime;
            case "query.is_moving","q.is_moving" -> this.limbSpeed>.01?1:0;
                case "frame_time" -> 0.0166667;
                case "head_yaw", "query.head_y_rotation", "q.head_y_rotation" -> this.headYawDeg;
                case "head_pitch", "query.head_x_rotation", "q.head_x_rotation" -> this.headPitchDeg;
                case "swing_progress", "query.attack_time", "q.attack_time" -> this.swingProgress;
                case "id" -> this.id;
                case "pos_x" -> this.posX;
                case "pos_y" -> this.posY;
                case "pos_z" -> this.posZ;
                case "is_riding", "query.is_riding", "q.is_riding" -> this.isRiding;
                case "is_sitting" -> this.isSitting;
                case "is_sprinting", "query.is_sprinting", "q.is_sprinting" -> this.isSprinting;
                case "is_in_water", "is_wet", "query.is_in_water", "q.is_in_water" -> this.isInWater;
                case "is_swimming", "query.is_swimming", "q.is_swimming" -> this.isSwimming;
                case "is_sneaking", "query.is_sneaking", "q.is_sneaking" -> this.isSneaking;
                case "is_child", "query.is_baby", "q.is_baby" -> this.isChild;
                case "is_hurt" -> this.isHurt;
                case "hurt_time" -> this.hurtTime;
                case "is_alive" -> 1.0;
                case "is_on_ground", "query.is_on_ground", "q.is_on_ground" -> this.isOnGround;
                case "is_crawling", "is_gliding", "is_climbing", "is_first_person_hand", "day_time", "rule_index" -> 0.0;
                case "move_forward" -> this.limbSpeed;
                case "move_strafing" -> 0.0;
                default -> {
                    int var5_5 = string.indexOf(46);
                    if (var5_5 > 0) {
                        int var6_6 = OpenAnimations.mapBoneName(string.substring(0, var5_5));
                        int var7_7 = OpenAnimations.mapJemProp(string.substring(var5_5 + 1));
                        if (var6_6 >= 0 && var6_6 < 12 && var7_7 >= 0) {
                            yield this.bones[var6_6 * 9 + var7_7];
                        }
                    }
                    yield 0.0;
                }
            };
        }

        void applyTo(PlayerModel<?> var1, float[] var2, boolean var3, float var4, boolean var5) {
         float var6 = Math.clamp(var4, 0.0F, var3 ? 1.0F : 2.5F);

         for (int var7 = 0; var7 < 6; var7++) {
            if(!var5||!protectedBone(var7)){
               ModelPart var8 = OpenAnimations.bonePart(var1, var7);
               if (var8 != null) {
                  this.applyBoneToPart(var8, var2, var7, var6);
               }
            }
         }

         OpenAnimations.syncOuterLayers(var1);

         for (int var9 = 6; var9 < 12; var9++) {
            if((!var5||!protectedBone(var9))&&this.anyBoneTouched(var9)){
               outerMask |= 1<<var9;
               ModelPart var10 = OpenAnimations.bonePart(var1, var9);
               if (var10 != null) {
                  this.applyBoneToPart(var10, var2, var9, var6);
               }
            }
         }
      }

      void applyToArray(float[] var1, float[] var2, boolean var3, float var4, boolean var5) {
         float var6 = Math.clamp(var4, 0.0F, var3 ? 1.0F : 2.5F);

         for (int var7 = 0; var7 < 6; var7++) {
            if (!var5 || var7 != 2 && var7 != 3) {
               int var8 = var7 * 9;

               for (int var9 = 0; var9 < 6; var9++) {
                  if (touched[var8 + var9]) var1[var8 + var9] = this.blendProp(var2, var8 + var9, var6);
               }

               for (int var12 = 6; var12 < 9; var12++) {
                  if (touched[var8 + var12]) var1[var8 + var12] = Math.clamp(this.blendProp(var2, var8 + var12, var6), 0.25F, 2.5F);
               }
            }
         }

         System.arraycopy(var1, 0, var1, 54, 54);

         for (int var10 = 6; var10 < 12; var10++) {
            if ((!var5 || var10 != 8 && var10 != 9) && this.anyBoneTouched(var10)) {
               int var11 = var10 * 9;

               for (int var13 = 0; var13 < 6; var13++) {
                  if (touched[var11 + var13]) var1[var11 + var13] = this.blendProp(var2, var11 + var13, var6);
               }

               for (int var14 = 6; var14 < 9; var14++) {
                  if (touched[var11 + var14]) var1[var11 + var14] = Math.clamp(this.blendProp(var2, var11 + var14, var6), 0.25F, 2.5F);
               }
            }
         }
      }

      private boolean anyBoneTouched(int var1) {
         int var2 = var1 * 9;

         for (int var3 = 0; var3 < 9; var3++) {
            if (this.touched[var2 + var3]) {
               return true;
            }
         }

         return false;
      }

      private void applyBoneToPart(ModelPart var1, float[] var2, int var3, float var4) {
         int var5 = var3 * 9;
         if (touched[var5+0]) var1.x = this.blendProp(var2, var5, var4);
         if (touched[var5+1]) var1.y = this.blendProp(var2, var5 + 1, var4);
         if (touched[var5+2]) var1.z = this.blendProp(var2, var5 + 2, var4);
         if (touched[var5+3]) var1.xRot = this.blendProp(var2, var5 + 3, var4);
         if (touched[var5+4]) var1.yRot = this.blendProp(var2, var5 + 4, var4);
         if (touched[var5+5]) var1.zRot = this.blendProp(var2, var5 + 5, var4);
         if (touched[var5+6]) var1.xScale = Math.clamp(this.blendProp(var2, var5 + 6, var4), 0.25F, 2.5F);
         if (touched[var5+7]) var1.yScale = Math.clamp(this.blendProp(var2, var5 + 7, var4), 0.25F, 2.5F);
         if (touched[var5+8]) var1.zScale = Math.clamp(this.blendProp(var2, var5 + 8, var4), 0.25F, 2.5F);
      }

      private float blendProp(float[] var1, int var2, float var3) {
         if (!this.touched[var2]) {
            return var1[var2];
         } else {
            float var4 = var1[var2];
            float var5 = this.bones[var2];
            return var4 + (var5 - var4) * var3;
         }
      }
   }

   @FunctionalInterface
   interface Expr {
      double eval(OpenAnimations.EvalContext var1);
   }

   static final class ExprParser {
      private final String src;
      private final boolean molangDegrees;
      private int pos;
      private int depth;

      private ExprParser(String var1, boolean var2) {
         this.src = var1;
         this.molangDegrees = var2;
      }

      static OpenAnimations.Expr parse(String var0, boolean var1) {
         if (var0 != null && !var0.isBlank() && var0.length() <= 16384) {
            try {
               String source=var0.trim().toLowerCase(Locale.ROOT);
               if(var1&&(source.contains(";")||source.startsWith("return")||source.indexOf('=')>0)){
                  ArrayList<Expr> steps=new ArrayList<>();
                  for(String raw:source.split(";")){
                     String part=raw.trim();if(part.isEmpty())continue;
                     boolean ret=part.startsWith("return") && (part.length()==6 || !Character.isJavaIdentifierPart(part.charAt(6)));
                     if(ret)part=part.substring(6).trim();
                     int eq=part.indexOf('=');
                     if(!ret&&eq>0&&part.substring(0,eq).trim().matches("(?:t|temp|v|variable)\\.[a-zA-Z0-9_]+")&&!part.startsWith("==",eq)){
                        int slot=variable(part.substring(0,eq).trim().toLowerCase(Locale.ROOT));
                        Expr rhs=single(part.substring(eq+1),true);
                        steps.add(ctx->ctx.set(slot,rhs.eval(ctx)));
                     }else steps.add(single(part,true));
                     if(ret)break;
                  }
                  if(steps.isEmpty())return null;
                  return ctx->{double out=0;for(int i=0;i<steps.size();i++)out=steps.get(i).eval(ctx);return out;};
               }
               return single(source,var1);
            } catch (RuntimeException var3) {
               throw new IllegalArgumentException("Invalid animation expression",var3);
            }
         } else {
            return null;
         }
      }

      private static Expr single(String s,boolean molang){
         var p=new ExprParser(s.trim(),molang);
         Expr out=p.parseTernary();p.skipWs();
         if(p.pos!=p.src.length())throw new IllegalArgumentException("trailing input");
         return out;
      }
      private void enter() {
         if (++this.depth > 64) {
            throw new IllegalStateException("Expression nesting depth exceeded");
         }
      }

      private void leave() {
         this.depth--;
      }

      private void skipWs() {
         while (this.pos < this.src.length() && Character.isWhitespace(this.src.charAt(this.pos))) {
            this.pos++;
         }
      }

      private boolean match(String var1) {
         this.skipWs();
         if (this.src.startsWith(var1, this.pos)) {
            this.pos = this.pos + var1.length();
            return true;
         } else {
            return false;
         }
      }

      private OpenAnimations.Expr parseTernary() {
         this.enter();

         try {
            OpenAnimations.Expr var1 = this.parseOr();
            if (this.match("?")) {
               OpenAnimations.Expr var2 = this.parseTernary();
               if (!this.match(":")) throw new IllegalArgumentException("Missing ternary colon");
               {
                  OpenAnimations.Expr var3 = this.parseTernary();
                  return var3x -> var1.eval(var3x) != 0.0 ? var2.eval(var3x) : var3.eval(var3x);
               }
            }

            return var1;
         } finally {
            this.leave();
         }
      }

      private OpenAnimations.Expr parseOr() {
         OpenAnimations.Expr var1 = this.parseAnd();

         while (this.match("||")) {
            OpenAnimations.Expr var2 = var1;
            OpenAnimations.Expr var3 = this.parseAnd();
            var1 = var2x -> var2.eval(var2x) == 0.0 && var3.eval(var2x) == 0.0 ? 0.0 : 1.0;
         }

         return var1;
      }

      private OpenAnimations.Expr parseAnd() {
         OpenAnimations.Expr var1 = this.parseCmp();

         while (this.match("&&")) {
            OpenAnimations.Expr var2 = var1;
            OpenAnimations.Expr var3 = this.parseCmp();
            var1 = var2x -> var2.eval(var2x) != 0.0 && var3.eval(var2x) != 0.0 ? 1.0 : 0.0;
         }

         return var1;
      }

      private Expr parseCmp(){
         Expr value=relation();
         for(;;){
            boolean equal=match("==");
            if(!equal&&!match("!="))return value;
            Expr l=value,r=relation();
            value=c->(Math.abs(l.eval(c)-r.eval(c))<1e-6)==equal?1:0;
         }
      }
      private Expr relation(){
         Expr value=parseAdd();
         for(;;){
            Expr l=value;
            if(match("<=")){Expr r=parseAdd();value=c->l.eval(c)<=r.eval(c)?1:0;}
            else if(match(">=")){Expr r=parseAdd();value=c->l.eval(c)>=r.eval(c)?1:0;}
            else if(match("<")){Expr r=parseAdd();value=c->l.eval(c)<r.eval(c)?1:0;}
            else if(match(">")){Expr r=parseAdd();value=c->l.eval(c)>r.eval(c)?1:0;}
            else return value;
         }
      }

      private OpenAnimations.Expr parseAdd() {
         OpenAnimations.Expr var1 = this.parseMul();

         while (true) {
            while (!this.match("+")) {
               if (!this.match("-")) {
                  return var1;
               }

               OpenAnimations.Expr var2 = var1;
               OpenAnimations.Expr var3 = this.parseMul();
               var1 = var2x -> var2.eval(var2x) - var3.eval(var2x);
            }

            OpenAnimations.Expr var4 = var1;
            OpenAnimations.Expr var5 = this.parseMul();
            var1 = var2x -> var4.eval(var2x) + var5.eval(var2x);
         }
      }

      private OpenAnimations.Expr parseMul() {
         OpenAnimations.Expr var1 = this.parseUnary();

         while (true) {
            while (!this.match("*")) {
               if (this.match("/")) {
                  OpenAnimations.Expr lhs = var1;
                  OpenAnimations.Expr var3 = this.parseUnary();
                  var1 = var2x -> {
                     double var3x = var3.eval(var2x);
                     return Math.abs(var3x) < 1.0E-9 ? 0.0 : lhs.eval(var2x) / var3x;
                  };
               } else {
                  if (!this.match("%")) {
                     return var1;
                  }

                  OpenAnimations.Expr var2 = var1;
                  OpenAnimations.Expr var5 = this.parseUnary();
                  var1 = var2x -> {
                     double var3x = var5.eval(var2x);
                     return Math.abs(var3x) < 1.0E-9 ? 0.0 : var2.eval(var2x) % var3x;
                  };
               }
            }

            OpenAnimations.Expr var4 = var1;
            OpenAnimations.Expr var6 = this.parseUnary();
            var1 = var2x -> var4.eval(var2x) * var6.eval(var2x);
         }
      }

      private OpenAnimations.Expr parseUnary() {
         this.enter();

         OpenAnimations.Expr var2;
         try {
            if (this.match("-")) {
               OpenAnimations.Expr var8 = this.parseUnary();
               return var1x -> -var8.eval(var1x);
            }

            if (this.match("+")) {
               return this.parseUnary();
            }

            if (!this.match("!")) {
               return this.parsePrimary();
            }

            OpenAnimations.Expr var1 = this.parseUnary();
            var2 = var1x -> var1.eval(var1x) == 0.0 ? 1.0 : 0.0;
         } finally {
            this.leave();
         }

         return var2;
      }

      private OpenAnimations.Expr parsePrimary() {
         this.skipWs();
         if (this.pos >= this.src.length()) {
            throw new IllegalArgumentException("Missing operand");
         } else if (this.match("(")) {
            OpenAnimations.Expr var5 = this.parseTernary();
            if (!this.match(")")) throw new IllegalArgumentException("Missing right parenthesis");
            return var5;
         } else {
            char var1 = this.src.charAt(this.pos);
            if ((var1 < '0' || var1 > '9') && var1 != '.') {
               if (!Character.isLetter(var1) && var1 != '_') {
                  
                  throw new IllegalArgumentException("Invalid character at "+this.pos);
               } else {
                  int var6;
                  for (var6 = this.pos; this.pos < this.src.length(); this.pos++) {
                     char var3 = this.src.charAt(this.pos);
                     if (!Character.isLetterOrDigit(var3) && var3 != '_' && var3 != '.') {
                        break;
                     }
                  }

                  String var7 = this.src.substring(var6, this.pos).toLowerCase(Locale.ROOT);
                  if (!this.match("(")) {
               if(var7.startsWith("var.")||var7.startsWith("varb.")||var7.startsWith("t.")||var7.startsWith("temp.")||var7.startsWith("v.")||var7.startsWith("variable.")){
                  int idx=variable(var7);return ctx->ctx.variables[idx];
               }
               int dot=var7.indexOf('.');
               if(dot>0) {
                  int bone=mapBoneName(var7.substring(0,dot)),prop=mapJemProp(var7.substring(dot+1));
                  if(bone>=0&&bone<12&&prop>=0){int idx=bone*9+prop;return ctx->ctx.bones[idx];}
               }
               return ctx->ctx.resolve(var7);
                  } else {
                     ArrayList var4 = new ArrayList(4);
                     if (!this.match(")")) {
                        do {
                           var4.add(this.parseTernary());
                        } while (this.match(","));

                        if (!this.match(")")) throw new IllegalArgumentException("Missing right parenthesis");
                     }

                     return buildFunction(var7, var4, this.molangDegrees);
                  }
               }
            } else {
               int var2 = this.pos;

               while (this.pos < this.src.length() && (Character.isDigit(this.src.charAt(this.pos)) || this.src.charAt(this.pos) == '.')) {
                  this.pos++;
               }

               if (this.pos < this.src.length() && (this.src.charAt(this.pos) == 'e' || this.src.charAt(this.pos) == 'E')) {
                  this.pos++;
                  if (this.pos < this.src.length() && (this.src.charAt(this.pos) == '+' || this.src.charAt(this.pos) == '-')) {
                     this.pos++;
                  }

                  while (this.pos < this.src.length() && Character.isDigit(this.src.charAt(this.pos))) {
                     this.pos++;
                  }
               }

               return new OpenAnimations.ConstExpr(Double.parseDouble(this.src.substring(var2, this.pos)));
            }
         }
      }

      private static OpenAnimations.Expr buildFunction(String var0, List<OpenAnimations.Expr> var1, boolean var2) {
         String var3 = var0.startsWith("math.") ? var0.substring(5) : var0;
         boolean var4 = var2 || var0.startsWith("math.");

         return switch (var3) {
            case "sin" -> var1.size() >= 1
               ? (
                  var4
                     ? var1x -> Math.sin(((OpenAnimations.Expr)var1.get(0)).eval(var1x) * (float) (Math.PI / 180.0))
                     : var1x -> Math.sin(((OpenAnimations.Expr)var1.get(0)).eval(var1x))
               )
               : new OpenAnimations.ConstExpr(0.0);
            case "cos" -> var1.size() >= 1
               ? (
                  var4
                     ? var1x -> Math.cos(((OpenAnimations.Expr)var1.get(0)).eval(var1x) * (float) (Math.PI / 180.0))
                     : var1x -> Math.cos(((OpenAnimations.Expr)var1.get(0)).eval(var1x))
               )
               : new OpenAnimations.ConstExpr(1.0);
            case "tan" -> var1.size() >= 1
               ? (
                  var4
                     ? var1x -> Math.tan(((OpenAnimations.Expr)var1.get(0)).eval(var1x) * (float) (Math.PI / 180.0))
                     : var1x -> Math.tan(((OpenAnimations.Expr)var1.get(0)).eval(var1x))
               )
               : new OpenAnimations.ConstExpr(0.0);
            case "asin" -> var1.size() >= 1
               ? var1x -> (var4?RAD_TO_DEG:1.0)*Math.asin(Math.clamp(((OpenAnimations.Expr)var1.get(0)).eval(var1x), -1.0, 1.0))
               : new OpenAnimations.ConstExpr(0.0);
            case "acos" -> var1.size() >= 1
               ? var1x -> (var4?RAD_TO_DEG:1.0)*Math.acos(Math.clamp(((OpenAnimations.Expr)var1.get(0)).eval(var1x), -1.0, 1.0))
               : new OpenAnimations.ConstExpr(0.0);
            case "atan" -> var1.size() >= 1 ? var1x -> (var4?RAD_TO_DEG:1.0)*Math.atan(((OpenAnimations.Expr)var1.get(0)).eval(var1x)) : new OpenAnimations.ConstExpr(0.0);
            case "atan2" -> var1.size() >= 2
               ? var1x -> (var4?RAD_TO_DEG:1.0)*Math.atan2(((OpenAnimations.Expr)var1.get(0)).eval(var1x), ((OpenAnimations.Expr)var1.get(1)).eval(var1x))
               : new OpenAnimations.ConstExpr(0.0);
            case "torad" -> var1.size() >= 1
               ? var1x -> ((OpenAnimations.Expr)var1.get(0)).eval(var1x) * (float) (Math.PI / 180.0)
               : new OpenAnimations.ConstExpr(0.0);
            case "todeg" -> var1.size() >= 1
               ? var1x -> ((OpenAnimations.Expr)var1.get(0)).eval(var1x) * (float) (180.0 / Math.PI)
               : new OpenAnimations.ConstExpr(0.0);
            case "wraprad" -> var1.size() >= 1
               ? var1x -> OpenAnimations.wrapRad(((OpenAnimations.Expr)var1.get(0)).eval(var1x))
               : new OpenAnimations.ConstExpr(0.0);
            case "random" -> var1.isEmpty()?c->ThreadLocalRandom.current().nextDouble()
                :var1.size()==1?c->seededRandom(var1.get(0).eval(c))
                :c->{double lo=var1.get(0).eval(c),hi=var1.get(1).eval(c);return lo+(hi-lo)*ThreadLocalRandom.current().nextDouble();};
            case "abs" -> var1.size() >= 1 ? var1x -> Math.abs(((OpenAnimations.Expr)var1.get(0)).eval(var1x)) : new OpenAnimations.ConstExpr(0.0);
            case "floor" -> var1.size() >= 1 ? var1x -> Math.floor(((OpenAnimations.Expr)var1.get(0)).eval(var1x)) : new OpenAnimations.ConstExpr(0.0);
            case "ceil" -> var1.size() >= 1 ? var1x -> Math.ceil(((OpenAnimations.Expr)var1.get(0)).eval(var1x)) : new OpenAnimations.ConstExpr(0.0);
            case "round" -> var1.size() >= 1 ? var1x -> Math.rint(((OpenAnimations.Expr)var1.get(0)).eval(var1x)) : new OpenAnimations.ConstExpr(0.0);
            case "frac" -> var1.size() >= 1 ? var1x -> {
               double var2x = ((OpenAnimations.Expr)var1.get(0)).eval(var1x);
               return var2x - Math.floor(var2x);
            } : new OpenAnimations.ConstExpr(0.0);
            case "sqrt" -> var1.size() >= 1
               ? var1x -> Math.sqrt(Math.max(0.0, ((OpenAnimations.Expr)var1.get(0)).eval(var1x)))
               : new OpenAnimations.ConstExpr(0.0);
            case "signum" -> var1.size() >= 1 ? var1x -> Math.signum(((OpenAnimations.Expr)var1.get(0)).eval(var1x)) : new OpenAnimations.ConstExpr(0.0);
            case "pow" -> var1.size() >= 2
               ? var1x -> Math.pow(((OpenAnimations.Expr)var1.get(0)).eval(var1x), ((OpenAnimations.Expr)var1.get(1)).eval(var1x))
               : new OpenAnimations.ConstExpr(0.0);
            case "fmod", "mod" -> var1.size() >= 2 ? var1x -> {
               double var2x = ((OpenAnimations.Expr)var1.get(1)).eval(var1x);
               if (Math.abs(var2x) < 1.0E-9) {
                  return 0.0;
               } else {
                  double var4x = ((OpenAnimations.Expr)var1.get(0)).eval(var1x) % var2x;
                  return var4x < 0.0 ? var4x + Math.abs(var2x) : var4x;
               }
            } : new OpenAnimations.ConstExpr(0.0);
            case "min" -> var1.isEmpty() ? new OpenAnimations.ConstExpr(0.0) : var1x -> {
               double var2x = ((OpenAnimations.Expr)var1.get(0)).eval(var1x);

               for (int var4x = 1; var4x < var1.size(); var4x++) {
                  var2x = Math.min(var2x, ((OpenAnimations.Expr)var1.get(var4x)).eval(var1x));
               }

               return var2x;
            };
            case "max" -> var1.isEmpty() ? new OpenAnimations.ConstExpr(0.0) : var1x -> {
               double var2x = ((OpenAnimations.Expr)var1.get(0)).eval(var1x);

               for (int var4x = 1; var4x < var1.size(); var4x++) {
                  var2x = Math.max(var2x, ((OpenAnimations.Expr)var1.get(var4x)).eval(var1x));
               }

               return var2x;
            };
            case "clamp" -> var1.size() >= 3 ? var1x -> {
               double var2x = ((OpenAnimations.Expr)var1.get(0)).eval(var1x);
               double var4x = ((OpenAnimations.Expr)var1.get(1)).eval(var1x);
               double var6 = ((OpenAnimations.Expr)var1.get(2)).eval(var1x);
               return Math.max(var4x, Math.min(var6, var2x));
            } : new OpenAnimations.ConstExpr(0.0);
            case "lerp" -> var1.size() >= 3 ? var2x -> {
               if (var4) {
                  double var9 = ((OpenAnimations.Expr)var1.get(0)).eval(var2x);
                  double var10 = ((OpenAnimations.Expr)var1.get(1)).eval(var2x);
                  double var11 = ((OpenAnimations.Expr)var1.get(2)).eval(var2x);
                  return var9 + (var10 - var9) * var11;
               } else {
                  double var3x = ((OpenAnimations.Expr)var1.get(0)).eval(var2x);
                  double var5 = ((OpenAnimations.Expr)var1.get(1)).eval(var2x);
                  double var7 = ((OpenAnimations.Expr)var1.get(2)).eval(var2x);
                  return var5 + (var7 - var5) * var3x;
               }
            } : new OpenAnimations.ConstExpr(0.0);
            case "between" -> var1.size() >= 3 ? var1x -> {
               double var2x = ((OpenAnimations.Expr)var1.get(0)).eval(var1x);
               return var2x >= ((OpenAnimations.Expr)var1.get(1)).eval(var1x) && var2x <= ((OpenAnimations.Expr)var1.get(2)).eval(var1x) ? 1.0 : 0.0;
            } : new OpenAnimations.ConstExpr(0.0);
            case "equals" -> var1.size() >= 3
               ? var1x -> Math.abs(((OpenAnimations.Expr)var1.get(0)).eval(var1x) - ((OpenAnimations.Expr)var1.get(1)).eval(var1x))
                     <= ((OpenAnimations.Expr)var1.get(2)).eval(var1x)
                  ? 1.0
                  : 0.0
               : new OpenAnimations.ConstExpr(0.0);
            case "in" -> var1.size() >= 2 ? var1x -> {
               double var2x = ((OpenAnimations.Expr)var1.get(0)).eval(var1x);

               for (int var4x = 1; var4x < var1.size(); var4x++) {
                  if (Math.abs(var2x - ((OpenAnimations.Expr)var1.get(var4x)).eval(var1x)) < 1.0E-6) {
                     return 1.0;
                  }
               }

               return 0.0;
            } : new OpenAnimations.ConstExpr(0.0);
            case "if" -> var1.size() >= 3 ? var1x -> {
               for (int var2x = 0; var2x + 1 < var1.size(); var2x += 2) {
                  if (((OpenAnimations.Expr)var1.get(var2x)).eval(var1x) != 0.0) {
                     return ((OpenAnimations.Expr)var1.get(var2x + 1)).eval(var1x);
                  }
               }

               return (var1.size() & 1) == 1 ? ((OpenAnimations.Expr)var1.get(var1.size() - 1)).eval(var1x) : 0.0;
            } : new OpenAnimations.ConstExpr(0.0);
            default -> new OpenAnimations.ConstExpr(0.0);
         };
      }
   }

   private record JemAssign(int varName, int bone, int prop, OpenAnimations.Expr expr) {
   }

   static final class JemProgram {
      final List<OpenAnimations.JemAssign> assigns;

      JemProgram(List<OpenAnimations.JemAssign> var1) {
         this.assigns = var1;
      }

      void execute(OpenAnimations.EvalContext var1) {
         int var2 = 0;

         for (int var3 = this.assigns.size(); var2 < var3; var2++) {
            OpenAnimations.JemAssign var4 = this.assigns.get(var2);
            double var5 = var4.expr.eval(var1);
            if (Double.isFinite(var5)) {
               if(var4.varName>=0){
                  var1.set(var4.varName,var5);
               } else if (var4.bone >= 0 && var4.bone < 12 && var4.prop >= 0 && var4.prop < 9) {
                  int var7 = var4.bone * 9 + var4.prop;
                  var1.bones[var7] = (float)var5;
                  var1.touched[var7] = true;
               }
            }
         }
      }
   }

   private record KeyFrameTmp(OpenAnimations.Expr[] vec, boolean catmull,Expr[] pre) {
   }

   private record ManifestEntry(String ns, OpenAnimations.PackManifest manifest) {
   }

   static final class PackManifest {
      int priority = 100;
      String blendMode;
      Float intensity;
      List<String> jem = new ArrayList<>();
      List<String> keyframes = new ArrayList<>();
      Map<String, String> states = new LinkedHashMap<>();
      Map<String, Map<String, String>> packs = new LinkedHashMap<>();
   }
}
