package dev.bustling;
import net.minecraftforge.event.TickEvent;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.FileUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;

public final class CrowdStructureLayouts {
   private static final Logger LOG = System.getLogger("Bustling");
   private static final String SUFFIX = ".bustling.json";
   private static final Map<StructureTemplate, ResourceLocation> IDS = Collections.synchronizedMap(new WeakHashMap<>());
   private static final ConcurrentLinkedQueue<CrowdStructureLayouts.Insertion> INSERTIONS = new ConcurrentLinkedQueue<>();
   private static volatile CrowdStructureLayouts.PackProfiles profiles = new CrowdStructureLayouts.PackProfiles(Map.of(), Map.of());

   private CrowdStructureLayouts() {
   }

   static void reload(AddReloadListenerEvent var0) {
      var0.addListener(
         new SimplePreparableReloadListener<CrowdStructureLayouts.PackProfiles>() {
            protected CrowdStructureLayouts.PackProfiles prepare(ResourceManager var1, ProfilerFiller var2) {
               return new CrowdStructureLayouts.PackProfiles(
                  CrowdStructureLayouts.readPack(var1, "bustling/structures"), CrowdStructureLayouts.readPack(var1, "bustling/structure_starts")
               );
            }

            protected void apply(CrowdStructureLayouts.PackProfiles var1, ResourceManager var2, ProfilerFiller var3) {
               CrowdStructureLayouts.profiles = var1;
            }
         }
      );
   }

   private static Map<ResourceLocation, StructureLayoutProfile> readPack(ResourceManager var0, String var1) {
      FileToIdConverter var2 = FileToIdConverter.json(var1);
      HashMap var3 = new HashMap();
      var2.listMatchingResources(var0).forEach((var2x, var3x) -> {
         try (InputStream var6 = var3x.open()) {
            var3.put(var2.fileToId(var2x), StructureLayoutProfile.read(var6));
         } catch (RuntimeException | IOException var15) {
            LOG.log(Level.WARNING, "Skipped invalid structure layout profile " + var2x, var15);
         }
      });
      return Map.copyOf(var3);
   }

   public static void identify(StructureTemplate var0, ResourceLocation var1) {
      IDS.put(var0, var1);
   }

   public static void export(ServerLevel var0, String var1, BlockPos var2, Vec3i var3) {
      ResourceLocation var4 = ResourceLocation.tryParse(var1);
      if (var4 != null && ServerCrowdStore.writable()) {
         try {
            Path var5 = file(var0, var4, ".bustling.json");
            StructureLayoutProfile var6 = ServerCrowdStore.captureStructure(var0, var2, var3);
            if (var6.layouts().isEmpty() && Files.notExists(var5)) {
               return;
            }

            String var7 = fingerprint(file(var0, var4, ".nbt"));
            byte[] var8 = new StructureLayoutProfile(var6.version(), var6.layouts(), var7).encode();
            Files.createDirectories(var5.getParent());
            Path var9 = Files.createTempFile(var5.getParent(), "bustling-structure-", ".tmp");

            try {
               Files.write(var9, var8);

               try {
                  Files.move(var9, var5, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
               } catch (AtomicMoveNotSupportedException var14) {
                  Files.move(var9, var5, StandardCopyOption.REPLACE_EXISTING);
               }
            } finally {
               Files.deleteIfExists(var9);
            }
         } catch (RuntimeException | IOException var16) {
            LOG.log(Level.WARNING, "Could not export crowd layouts for " + var4, var16);
         }
      }
   }

   private static Path file(ServerLevel var0, ResourceLocation var1, String var2) throws IOException {
      Path var3 = var0.getServer().getWorldPath(LevelResource.GENERATED_DIR).toAbsolutePath().normalize();
      Path var4 = var3.resolve(var1.getNamespace()).resolve("structures").normalize();
      Path var5 = FileUtil.createPathToResource(var4, var1.getPath(), var2).normalize();
      if (var4.startsWith(var3) && var5.startsWith(var4) && FileUtil.isPathPortable(var5)) {
         return var5;
      } else {
         throw new IOException("Invalid structure layout path");
      }
   }

   // $VF: Could not inline inconsistent finally blocks
   // Please report this to the Vineflower issue tracker, at https://github.com/Vineflower/vineflower/issues with a copy of the class file (if you have the rights to distribute it!)
   private static String fingerprint(Path var0) throws IOException {
      try (DigestInputStream var3 = new DigestInputStream(Files.newInputStream(var0), MessageDigest.getInstance("SHA-256"))) {
         var3.transferTo(OutputStream.nullOutputStream());
         return HexFormat.of().formatHex(var3.getMessageDigest().digest());
      } catch (NoSuchAlgorithmException var12) {
         throw new IllegalStateException(var12);
      }
   }

   // $VF: Could not inline inconsistent finally blocks
   // Please report this to the Vineflower issue tracker, at https://github.com/Vineflower/vineflower/issues with a copy of the class file (if you have the rights to distribute it!)
   public static void templatePlaced(StructureTemplate var0, ServerLevelAccessor var1, BlockPos var2, StructurePlaceSettings var3) {
      if (var1 instanceof ServerLevel || var1 instanceof WorldGenRegion) {
         ResourceLocation var4 = IDS.get(var0);
         if (var4 != null) {
            StructureLayoutProfile var5 = profiles.templates.get(var4);
            if (var1 instanceof ServerLevel var6) {
               try {
                  Path var7 = file(var6, var4, ".bustling.json");
                  if (Files.isRegularFile(var7)) {
                     try (InputStream var10 = Files.newInputStream(var7)) {
                        var5 = StructureLayoutProfile.read(var10);
                     }

                     if (var5.templateSha256() != null && !var5.templateSha256().equals(fingerprint(file(var6, var4, ".nbt")))) {
                        LOG.log(Level.WARNING, "Skipped crowd layouts that do not match structure " + var4);
                        return;
                     }
                  }
               } catch (RuntimeException | IOException var19) {
                  LOG.log(Level.WARNING, "Could not load crowd layouts for " + var4, var19);
                  return;
               }
            }

            schedule(var5, var1, var2, var3, var3.getBoundingBox(), "template:" + var4);
         }
      }
   }

   public static void startPlaced(StructureStart var0, WorldGenLevel var1, BoundingBox var2) {
      Map var3 = profiles.starts;
      if (!var3.isEmpty() && var0.isValid()) {
         ResourceLocation var4 = var1.registryAccess().registryOrThrow(Registries.STRUCTURE).getKey(var0.getStructure());
         StructureLayoutProfile var5 = var4 == null ? null : (StructureLayoutProfile)var3.get(var4);
         if (var5 != null) {
            BoundingBox var6 = ((StructurePiece)Compat1201.first(var0.getPieces())).getBoundingBox();
            BlockPos var7 = new BlockPos(var6.minX(), var6.minY(), var6.minZ());
            schedule(var5, var1, var7, new StructurePlaceSettings(), var2, "start:" + var4 + ":" + var0.getChunkPos().toLong());
         }
      }
   }

   private static void schedule(
      StructureLayoutProfile var0, ServerLevelAccessor var1, BlockPos var2, StructurePlaceSettings var3, BoundingBox var4, String var5
   ) {
      if (var0 != null && !var0.layouts().isEmpty()) {
         ServerLevel var6 = var1.getLevel();
         String var7 = var6.dimension().location().toString();
         ChunkPos var8 = var1 instanceof WorldGenRegion var9 ? var9.getCenter() : null;
         ArrayList var10 = new ArrayList();

         for (int var11 = 0; var11 < var0.layouts().size(); var11++) {
            BlockPos var12 = var0.placementAnchor(var11, var2, var3);
            if ((var4 == null || var4.isInside(var12)) && !var1.isOutsideBuildHeight(var12) && (var8 == null || var8.equals(new ChunkPos(var12)))) {
               CrowdData.Emitter var13 = var0.instantiate(var11, var7, var5, var2, var3);
               if (CrowdEdits.valid(var13) && (!DiffuserData.isDiffuser(var13) || var1.getBlockState(var12).is(Blocks.SPAWNER))) {
                  var10.add(var13);
               }
            }
         }

         if (!var10.isEmpty()) {
            INSERTIONS.add(new CrowdStructureLayouts.Insertion(var6, List.copyOf(var10)));
         }
      }
   }

   static void tick(TickEvent.ServerTickEvent var0) {
        if (var0.phase != TickEvent.Phase.END) return;
      drain(var0.getServer(), 16);
   }

   static void stopping(ServerStoppingEvent var0) {
      drain(var0.getServer(), Integer.MAX_VALUE);
   }

   static void stopped(ServerStoppedEvent var0) {
      INSERTIONS.removeIf(var1 -> var1.level.getServer() == var0.getServer());
   }

   private static void drain(MinecraftServer var0, int var1) {
      if (!INSERTIONS.isEmpty()) {
         while (var1-- > 0) {
            CrowdStructureLayouts.Insertion var2 = INSERTIONS.poll();
            if (var2 == null) {
               break;
            }

            if (var2.level.getServer() == var0) {
               ServerCrowdStore.insertStructureLayouts(var2.level, var2.layouts);
            }
         }
      }
   }

   private record Insertion(ServerLevel level, List<CrowdData.Emitter> layouts) {
   }

   private record PackProfiles(Map<ResourceLocation, StructureLayoutProfile> templates, Map<ResourceLocation, StructureLayoutProfile> starts) {
   }
}
