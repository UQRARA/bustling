"""Minimal external APIs for testing the compiled audio and device handling without a mod archive."""
from pathlib import Path
import sys

ROOT = Path(sys.argv[1])
SOURCES = {
'net.minecraft.resources.ResourceLocation': '''
public record ResourceLocation(String id) {
    public static ResourceLocation tryParse(String id) { return new ResourceLocation(id); }
    public String toString() { return id; }
}
''',
'net.minecraft.resources.ResourceKey': '''
public record ResourceKey<T>(ResourceLocation location) {
    public static <T> ResourceKey<T> create(ResourceKey<?> registry, ResourceLocation location) {
        return new ResourceKey<>(location);
    }
}
''',
'net.minecraft.core.registries.Registries': '''
import net.minecraft.resources.*;
public class Registries { public static final ResourceKey<?> DIMENSION = new ResourceKey<>(new ResourceLocation("dimension")); }
''',
'net.minecraft.util.Mth': 'public class Mth { public static int floor(double value) { return (int)Math.floor(value); } }',
'net.minecraft.world.level.ChunkPos': '''
public record ChunkPos(int x, int z) {
    public static long asLong(int x, int z) { return (x & 0xffffffffL) | (long)z << 32; }
}
''',
'net.minecraft.core.BlockPos': '''
public record BlockPos(int x, int y, int z) {
    public static BlockPos containing(double x, double y, double z) {
        return new BlockPos((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
    }
}
''',
'net.minecraft.world.phys.Vec3': '''
public class Vec3 {
    public final double x, y, z;
    public Vec3(double x, double y, double z) { this.x = x; this.y = y; this.z = z; }
}
''',
'net.minecraft.core.Holder': '''
public interface Holder<T> {
    T value();
    record Reference<T>(T value) implements Holder<T> {}
}
''',
'net.minecraft.util.RandomSource': 'public class RandomSource {}',
'net.minecraft.sounds.SoundEvent': '''
import net.minecraft.resources.ResourceLocation;
public record SoundEvent(ResourceLocation location) {
    public ResourceLocation getLocation() { return location; }
}
''',
'net.minecraft.sounds.SoundSource': 'public enum SoundSource { MASTER, PLAYERS }',
'net.minecraft.sounds.SoundEvents': '''
import net.minecraft.core.Holder.Reference;
import net.minecraft.resources.ResourceLocation;
public class SoundEvents {
    private static SoundEvent event(String name) { return new SoundEvent(new ResourceLocation(name)); }
    public static final SoundEvent BOOK_PAGE_TURN = event("item.book.page_turn"), BOOK_PUT = event("item.book.put"),
        LEVER_CLICK = event("block.lever.click"), GLASS_BREAK = event("block.glass.break");
    public static final Reference<SoundEvent> NOTE_BLOCK_BELL = new Reference<>(event("block.note_block.bell")),
        NOTE_BLOCK_HAT = new Reference<>(event("block.note_block.hat")),
        NOTE_BLOCK_BIT = new Reference<>(event("block.note_block.bit")),
        NOTE_BLOCK_XYLOPHONE = new Reference<>(event("block.note_block.xylophone")),
        NOTE_BLOCK_SNARE = new Reference<>(event("block.note_block.snare"));
}
''',
'net.minecraft.client.resources.sounds.SoundInstance': '''
import net.minecraft.util.RandomSource;
public interface SoundInstance {
    enum Attenuation { NONE }
    static RandomSource createUnseededRandom() { return new RandomSource(); }
}
''',
'net.minecraft.client.resources.sounds.SimpleSoundInstance': '''
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
public class SimpleSoundInstance implements SoundInstance {
    public final ResourceLocation id;
    public final SoundSource category;
    public final float volume, pitch;
    public final boolean relative;
    public SimpleSoundInstance(ResourceLocation id, SoundSource category, float volume, float pitch,
                               RandomSource rng, boolean looping, int delay, Attenuation attenuation,
                               double x, double y, double z, boolean relative) {
        this.id = id; this.category = category; this.volume = volume; this.pitch = pitch; this.relative = relative;
    }
}
''',
'net.minecraft.client.sounds.SoundManager': '''
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
public class SoundManager {
    public final List<SimpleSoundInstance> sounds = new ArrayList<>();
    public void play(SoundInstance sound) { sounds.add((SimpleSoundInstance) sound); }
}
''',
'net.minecraft.client.Options': '''
import net.minecraft.sounds.SoundSource;
public class Options {
    public float master = 1, players = 1;
    public float getSoundSourceVolume(SoundSource source) { return source == SoundSource.MASTER ? master : players; }
}
''',
'net.minecraft.world.level.biome.Biome': '''
import net.minecraft.core.BlockPos;
public record Biome(Precipitation precipitation) {
    public enum Precipitation { NONE, RAIN, SNOW }
    public Precipitation getPrecipitationAt(BlockPos pos) { return precipitation; }
}
''',
'net.minecraft.world.level.levelgen.Heightmap': '''
public class Heightmap { public enum Types { MOTION_BLOCKING } }
''',
'net.minecraft.world.level.dimension.DimensionType': '''
public record DimensionType(boolean hasSkyLight, boolean hasFixedTime) {}
''',
'net.minecraft.client.multiplayer.ClientLevel': '''
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
public class ClientLevel extends Level {
    public ResourceKey<Level> key = new ResourceKey<>(new ResourceLocation("minecraft:overworld"));
    public DimensionType dimensionType = new DimensionType(true, false);
    public Biome.Precipitation precipitation = Biome.Precipitation.RAIN;
    public long gameTime, dayTime = 6000;
    public float rainLevel;
    public int biomeReads;
    public ResourceKey<Level> dimension() { return key; }
    public DimensionType dimensionType() { return dimensionType; }
    public long getGameTime() { return gameTime; }
    public long getDayTime() { return dayTime; }
    public float getRainLevel(float tickDelta) { return rainLevel; }
    public boolean hasChunkAt(BlockPos pos) { return true; }
    public BlockPos getHeightmapPos(Heightmap.Types type, BlockPos pos) { return pos; }
    public Holder<Biome> getBiome(BlockPos pos) { biomeReads++; return new Holder.Reference<>(new Biome(precipitation)); }
}
''',
'net.minecraft.client.player.LocalPlayer': '''
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
public class LocalPlayer extends Player {
    public BlockPos blockPosition() { return new BlockPos(0, 64, 0); }
    public double getX() { return 0; }
    public double getY() { return 64; }
    public double getZ() { return 0; }
}
''',
'net.minecraft.client.Minecraft': '''
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.sounds.SoundManager;
public class Minecraft {
    private static final Minecraft INSTANCE = new Minecraft();
    public ClientLevel level = new ClientLevel();
    public LocalPlayer player = new LocalPlayer();
    public final Options options = new Options();
    private final SoundManager sound = new SoundManager();
    public net.minecraft.client.multiplayer.ClientPacketListener getConnection() { return new net.minecraft.client.multiplayer.ClientPacketListener(); }
    public static Minecraft getInstance() { return INSTANCE; }
    public SoundManager getSoundManager() { return sound; }
}
''',
'net.minecraft.client.multiplayer.ClientPacketListener': '''
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
public class ClientPacketListener {
    public boolean hasChannel(CustomPacketPayload.Type<?> kind) { return !kind.id().startsWith("layout_"); }
}
''',
'net.minecraft.world.item.Item': 'public class Item {}',
'net.minecraft.world.item.ItemStack': '''
public record ItemStack(Item item) {
    public Item getItem() { return item; }
}
''',
'net.minecraft.world.level.Level': 'public class Level { public net.minecraft.resources.ResourceKey<Level> dimension() { throw new UnsupportedOperationException(); } }',
'net.minecraft.world.level.block.state.BlockState': '''
import net.minecraft.world.level.block.Block;
public record BlockState(Block block) { public boolean is(Block value) { return block == value; } }
''',
'net.minecraft.world.level.block.Block': '''
import net.minecraft.world.level.block.state.BlockState;
public class Block {
    public static final int UPDATE_ALL = 3;
    public BlockState defaultBlockState() { return new BlockState(this); }
}
''',
# Seat configuration tests do not evaluate collision shapes.
'net.minecraft.world.level.block.StairBlock': """
public class StairBlock extends Block {}
""",
'net.minecraft.world.level.block.SlabBlock': """
public class SlabBlock extends Block {}
""",
'net.minecraft.world.level.block.state.properties.Property': """
public class Property<T extends Comparable<T>> {}
""",
'net.minecraft.world.level.block.state.properties.EnumProperty': """
public class EnumProperty<T extends Enum<T>> extends Property<T> {}
""",
'net.minecraft.world.level.block.state.properties.DirectionProperty': """
public class DirectionProperty extends Property<net.minecraft.core.Direction> {}
""",
'net.minecraft.core.Direction': 'public enum Direction { NORTH, SOUTH, EAST, WEST }',
'net.minecraft.world.level.block.state.properties.Half': 'public enum Half { BOTTOM, TOP }',
'net.minecraft.world.level.block.state.properties.SlabType': 'public enum SlabType { BOTTOM, TOP, DOUBLE }',
'net.minecraft.world.level.block.Blocks': 'public class Blocks { public static final Block AIR = new Block(), SPAWNER = new Block(); }',
'net.minecraft.world.entity.player.Player': 'public class Player {}',
'net.minecraft.world.entity.player.Abilities': 'public class Abilities { public boolean mayBuild = true; }',
'net.minecraft.server.level.ServerPlayer': '''
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.item.*;
public class ServerPlayer extends Player {
    public final Abilities abilities = new Abilities();
    public ItemStack held = new ItemStack(new dev.bustling.WandItem());
    public final ServerLevel level = new ServerLevel();
    public final MinecraftServer server = new MinecraftServer(level);
    public boolean spectator;
    public double distance;
    public ItemStack getMainHandItem() { return held; }
    public ServerLevel serverLevel() { return level; }
    public MinecraftServer getServer() { return server; }
    public boolean isSpectator() { return spectator; }
    public Abilities getAbilities() { return abilities; }
    public double distanceToSqr(double x, double y, double z) { return distance; }
}
''',
'net.minecraft.server.MinecraftServer': '''
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
public record MinecraftServer(ServerLevel level) {
    public java.nio.file.Path getWorldPath(net.minecraft.world.level.storage.LevelResource resource) {
        return java.nio.file.Path.of(System.getProperty("bustling.qa.world", System.getProperty("bustling.qa.config")));
    }
    public ServerLevel getLevel(ResourceKey<?> key) {
        return key.location().toString().equals(level.dimensionId) ? level : null;
    }
}
''',
'net.minecraft.world.level.storage.LevelResource': 'public final class LevelResource { public static final LevelResource ROOT = new LevelResource(); }',
'net.neoforged.neoforge.server.ServerLifecycleHooks': '''
public class ServerLifecycleHooks {
    public static net.minecraft.server.MinecraftServer currentServer;
    public static net.minecraft.server.MinecraftServer getCurrentServer() { return currentServer; }
}
''',
'dev.bustling.MobMotion': 'public class MobMotion { public static void dropGroup(String id) {} }',
'dev.bustling.AppearanceModes': 'public class AppearanceModes { public static boolean isWhite(CrowdData.Emitter e){ return !"entity".equals(e.appearance) && !"skin".equals(e.appearance); } public static java.util.List<CrowdData.Emitter.MobWeight> rows(CrowdData.Emitter e){ return e.mobs; } public static CrowdData.Emitter.MobWeight pickMob(CrowdData.Emitter e,int i){ return isWhite(e) || e.mobs.isEmpty() ? null : e.mobs.get(0); } }',
'dev.bustling.CrowdBounds': '''
public class CrowdBounds {
    public static boolean validPolygon(java.util.List<double[]> points) { return true; }
    public static double area(java.util.List<double[]> points) {
        double area = 0;
        for (int i = 0; i < points.size(); i++) {
            var a = points.get(i);
            var b = points.get((i + 1) % points.size());
            area += a[0] * b[2] - b[0] * a[2];
        }
        return Math.abs(area) * .5;
    }
    public static boolean segment(CrowdData.Emitter road, double x, double z, double nx, double nz, double radius) {
        int steps = Math.max(1, (int)Math.ceil(Math.hypot(nx-x, nz-z) / .24));
        for (int i = 0; i <= steps; i++) {
            double t = (double)i / steps;
            if (!inside(road, x + t*(nx-x), z + t*(nz-z), radius)) return false;
        }
        return true;
    }
    public static boolean inside(CrowdData.Emitter road, double x, double z, double radius) {
        if (!road.isLine()) return x >= road.a[0] + radius && x <= road.b[0] - radius
                && z >= road.a[2] + radius && z <= road.b[2] - radius;
        double room = Math.max(0, road.width * .5 - radius);
        var points = NodeGeometry.path(road);
        for (int i = 1; i < points.size(); i++) {
            var a = points.get(i - 1);
            var b = points.get(i);
            double dx = b[0] - a[0], dz = b[2] - a[2];
            double length = dx * dx + dz * dz;
            double t = length == 0 ? 0 : Math.clamp(((x - a[0]) * dx + (z - a[2]) * dz) / length, 0, 1);
            if (Math.hypot(x - a[0] - dx * t, z - a[2] - dz * t) <= room) return true;
        }
        return false;
    }
}
''',
'net.minecraft.server.level.ServerLevel': '''
import dev.bustling.*;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
public class ServerLevel extends Level {
    public boolean loaded = true, allowed = true, powered;
    public String dimensionId = "minecraft:overworld";
    public int reads, writes;
    public BlockState state = net.minecraft.world.level.block.Blocks.SPAWNER.defaultBlockState();
    public boolean hasChunkAt(BlockPos pos) { return loaded; }
    public boolean hasNeighborSignal(BlockPos pos) { return powered; }
    public boolean mayInteract(Player player, BlockPos pos) { return allowed; }
    public BlockState getBlockState(BlockPos pos) { reads++; return state; }
    public ResourceKey dimension() { return new ResourceKey(new ResourceLocation(dimensionId)); }
    public boolean setBlock(BlockPos pos, BlockState value, int flags) {
        writes++;
        state = value;
        ServerCrowdStore.removeDiffuser(DiffuserData.key(dimensionId, pos.x(), pos.y(), pos.z()));
        return true;
    }
}
''',
'net.neoforged.neoforge.event.tick.ServerTickEvent': '''
import net.minecraft.server.MinecraftServer;
public class ServerTickEvent {
    public record Post(MinecraftServer server) {
        public MinecraftServer getServer() { return server; }
    }
}
''',
'net.neoforged.neoforge.event.server.ServerAboutToStartEvent': 'public class ServerAboutToStartEvent {}',
'net.neoforged.bus.api.Event': 'public class Event {}',
'net.neoforged.bus.api.IEventBus': 'public interface IEventBus { <E extends Event> E post(E event); }',
'net.neoforged.neoforge.event.level.BlockEvent': '''
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.Event;
public class BlockEvent {
    public static class BreakEvent extends Event {
        public final Level level;
        public boolean canceled;
        public BreakEvent(Level level, BlockPos pos, BlockState state, Player player) { this.level = level; }
        public boolean isCanceled() { return canceled; }
    }
}
''',
'net.neoforged.neoforge.common.NeoForge': '''
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.*;
import net.neoforged.neoforge.event.level.BlockEvent.BreakEvent;
public class NeoForge {
    public static boolean cancel, replace;
    public static int events;
    public static final IEventBus EVENT_BUS = new IEventBus() {
        public <E extends Event> E post(E event) {
            if (event instanceof BreakEvent e) {
                events++;
                e.canceled = cancel;
                if (replace) ((ServerLevel) e.level).state = new Block().defaultBlockState();
            }
            return event;
        }
    };
}
''',
'net.neoforged.neoforge.registries.DeferredBlock': 'public record DeferredBlock(Object get) {}',
'net.neoforged.fml.loading.FMLPaths': '''
import java.nio.file.Path;
public enum FMLPaths {
    CONFIGDIR;
    public Path get() { return Path.of(System.getProperty("bustling.qa.config")); }
}
''',
'net.minecraft.network.protocol.common.custom.CustomPacketPayload': 'public interface CustomPacketPayload { record Type<T>(String id) {} }',
'net.neoforged.neoforge.network.PacketDistributor': '''
import java.util.ArrayList;
import java.util.List;
import dev.bustling.EditPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
public class PacketDistributor {
    public static final List<String> sent = new ArrayList<>();
    public static boolean connected = true;
    public static void sendToServer(CustomPacketPayload first, CustomPacketPayload... rest) {
        if (!connected) throw new IllegalStateException();
        sent.add(((EditPayload)first).json());
    }
}
''',
'dev.bustling.EditPayload': '''
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
public record EditPayload(String json) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<EditPayload> TYPE = new CustomPacketPayload.Type<>("edit");
}
''',
'dev.bustling.ToolItems': '''
import net.minecraft.world.item.ItemStack;
public class ToolItems { public static boolean isRegion(ItemStack stack) { return stack.getItem() instanceof WandItem; } }
''',
'dev.bustling.ToolModels': 'public class ToolModels { static void refreshDevices() {} }',
'dev.bustling.WandItem': 'public class WandItem extends net.minecraft.world.item.Item {}',
'dev.bustling.WorldItems': '''
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.registries.DeferredBlock;
public class WorldItems { public static final DeferredBlock DIFFUSER = new DeferredBlock(new Block()); }
''',
'dev.bustling.ToolConfig': '''
public class ToolConfig {
    public enum Mode { AREA, PATH, DELETE, NODES }
    public static Mode mode = Mode.AREA;
    public static boolean pushEnabled;
    public static int slowLevel;
    public static double pushRadius, size, groundMin, groundMax;
}
''',
'dev.bustling.CrowdData': '''
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import com.google.gson.Gson;
public class CrowdData {
    public static List<Emitter> EMITTERS = new ArrayList<>();
    public static Runnable reloadListener;
    public static void applyJson(String json) { EMITTERS = new Gson().fromJson(json, Root.class).emitters; }
    public static String toJson() { Root root = new Root(); root.emitters = EMITTERS; return new Gson().toJson(root); }
    public static void save() { ClientCrowdStore.save(); }
    public static String worldKey() { return "qa-world"; }
    public static class Root { public List<Emitter> emitters = new ArrayList<>(); }
    public static class Emitter {
        public String id, type, appearance;
        public String dim = "minecraft:overworld";
        public double[] a = {0, 64, 0}, b = {8, 64, 8};
        public List<double[]> polygon;
        public Map<Integer, Double> nodeRadii;
        public Map<Integer, String> pathJunctions;
        public String branchAt, branchEndAt;
        public Boolean openBoundary;
        public Boolean inverted;
        public java.util.UUID subLevel;
        public String pointType;
        public Double pointWeight, pointRadius;
        public Integer pointStay;
        public Double pointYaw;
        public String spawnTarget, spawnMode, waypointChain;
        public Integer spawnCount, waypointOrder;
        public Boolean waypointClosed;
        public List<CrowdTeams.Team> teams;
        public Map<String, String> objectSizes;
        public CrowdLoadouts.Profile equipment;
        public double diffuserRadius, diffuserDecay, stepHeight;
        public Double speedMin, speedMax;
        public double speed = 1, size = 1.875, spacing = .9, spread = 1.2, width = 3, alpha = .35, maxDist = 96, pushRadius = 6;
        public int diffuserLimit, density, count, groundMode;
        public int color = 15266559, slowLevel;
        public boolean enabled = true;
        public boolean ground = true, avoid = true, collide = true, pushEnabled = true;
        public Boolean redstoneControlled;
        public List<double[]> path = new ArrayList<>();
        public List<MobWeight> mobs = new ArrayList<>();
        public List<SkinWeight> skins = new ArrayList<>();
        public List<String> groundBlocks;
        public Emitter(String id, String type) { this.id=id; this.type=type; }
        public boolean isLine() { return "line".equals(type); }
        public void normalizeType() {}
        public void applyDensity() { count = density; }
        public static class MobWeight {
            public String id, nbt, name, entryId;
            public double weight;
            public MobWeight(String id, double weight, String nbt, String name) {
                this.id = id; this.weight = weight; this.nbt = nbt; this.name = name;
            }
        }
        public static class SkinWeight {
            public String id;
            public double weight;
            public SkinWeight(String id, double weight) { this.id = id; this.weight = weight; }
        }
    }
}
''',
'dev.bustling.SablePlots': '''
import java.util.UUID;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
final class SablePlots {
    static boolean validSpace(Level level, CrowdData.Emitter row, UUID id) { return id == null; }
    static Vec3 project(Level level, Vec3 pos) { return pos; }
}
''',
'dev.bustling.LayoutPayloads': '''
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
final class LayoutPayloads {
    static void resetServer() {}
    record Sync(LayoutTransfer.Part part) implements CustomPacketPayload {
        static final Type<Sync> TYPE = new Type<>("layout_sync");
    }
    record Edit(LayoutTransfer.Part part) implements CustomPacketPayload {
        static final Type<Edit> TYPE = new Type<>("layout_edit");
    }
}
''',
'net.neoforged.neoforge.client.event.ClientTickEvent': 'public class ClientTickEvent { public static class Post {} }',
'dev.bustling.ToolHud': 'public class ToolHud { public static void notify(String text) {} }',
'dev.bustling.BustlingNet': '''
import java.util.Map;
import net.minecraft.server.MinecraftServer;
public class BustlingNet {
    public static int syncs;
    public static int powerSyncs;
    public static Map<String, Boolean> lastPower;
    public static void broadcast() { syncs++; }
    static void sendLayouts(net.minecraft.server.level.ServerPlayer player) {}
    static void publish(CrowdEdits.Delta delta, net.minecraft.server.level.ServerPlayer sender, long sequence) {
        if (sender != null) accepted = true;
        broadcast();
    }
    public static boolean accepted;
    public static void acknowledge(net.minecraft.server.level.ServerPlayer player, long sequence, boolean success) { accepted = success; }
    public static void broadcastDevicePower(MinecraftServer server, Map<String, Boolean> changes) {
        powerSyncs++;
        lastPower = Map.copyOf(changes);
    }
}
''',
'dev.bustling.DeviceBlocks': '''
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
public class DeviceBlocks {
    static void prepareSpawner(ServerLevel level, BlockPos pos) {}
    static String key(ServerLevel level, BlockPos pos) {
        return DiffuserData.key(level.dimensionId, pos.x(), pos.y(), pos.z());
    }
}
''',
}
for name, source in SOURCES.items():
    path = ROOT.joinpath(*name.split(".")).with_suffix(".java")
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text("package " + name.rsplit(".", 1)[0] + ";\n" + source.strip() + "\n")
