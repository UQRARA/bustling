package dev.bustling;
import net.minecraftforge.event.TickEvent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ShortBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.loading.FMLPaths;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.EXTEfx;
import org.lwjgl.stb.STBVorbis;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/**
 * Client-side living soundscape engine v3 for Sound Field Devices.
 * Zero server tick cost; client tick strictly O(audible) with hard voice & PCM memory caps:
 *  - 3 spatial modes: plateau surround envelope, true 3D mono directional OpenAL, and bound Region/Path/District contour.
 *  - Soft fade-in / fade-out ramping (zero pop/click on range exit or redstone toggle) + random loop start offset.
 *  - Same-channel seamless multi-device merging with gain-weighted 3D centroid panning.
 *  - Throttled wall/door occlusion (5 Hz) + zone-aware local enclosure sensing + automatic OpenAL EFX EAXReverb (2 Hz 5-ray probe).
 *  - Crowd-attached & zone-contour-distributed 3D event sprinkles (ground / high / mixed layers, hard cap 4 voices).
 *  - Day/Night dual-track smooth crossfade + rain outdoor ducking + crowd density/agitation & alert crossfade.
 *  - Multiplayer missing custom-audio fallback to builtin pack + live UI diagnostic telemetry.
 */
public final class SoundDevicePlayer {
    public static final String BUILTIN_PREFIX = "builtin:";
    public static final String CUSTOM_PREFIX = "custom:";
    private static final String BUILTIN_PACK_ROOT = "/assets/bustling/sound_pack/";
    private static final String BUILTIN_MANIFEST = BUILTIN_PACK_ROOT + "manifest.json";
    private static final int MAX_CACHED_BUFFERS = 48;
    private static final long MAX_TOTAL_PCM_BYTES = 128L * 1024L * 1024L;
    private static final long MAX_DECODED_PCM_BYTES = 24L * 1024L * 1024L;
    private static final int MAX_ACTIVE_LOOP_VOICES = 12;
    private static final int MAX_SPRINKLE_VOICES = 4;
    private static final int MAX_OCCLUSION_RAYS_PER_CYCLE = 8;
    private static final long MAX_AUDIO_FILE_BYTES = 32L * 1024L * 1024L;

    public enum SoundSourceKind { BUILTIN, CUSTOM, VANILLA }

    public record SoundEntry(String id, String displayName, SoundSourceKind kind,
                             String category, String recommendedMode) {
        public boolean builtin() { return kind == SoundSourceKind.BUILTIN; }
        public boolean custom() { return kind == SoundSourceKind.CUSTOM; }
        public boolean vanilla() { return kind == SoundSourceKind.VANILLA; }
    }

    /** Real-time acoustic snapshot surfaced in SoundDeviceScreen's diagnostic footer. */
    public record LiveDiag(
            int gainPct,
            int occlusionPct,
            int reverbPct,
            String roomKey,
            int nearbyActors,
            int agitatedActors,
            int channelPeers,
            String boundZoneId,
            String muteReasonKey,
            boolean usingFallback
    ) {}

    /** Global soundscape console stats shown in SoundFieldHubScreen footer. */
    public record GlobalDiag(
            int totalDevices,
            int activeChannels,
            int activeVoices,
            int maxVoices,
            int reverbPct,
            String roomKey
    ) {}

    /** Aggregated per-channel acoustic diagnostics for SoundFieldHubScreen. */
    public record ChannelDiag(
            String channel,
            int nodeCount,
            int gainPct,
            int occlusionPct,
            int reverbPct,
            String roomKey,
            int nearbyActors,
            int agitatedActors,
            String activeStatusKey,
            boolean usingFallback
    ) {}

    private static final class ChannelSprinklePool {
        final List<CrowdData.Emitter> emitters = new ArrayList<>(4);
        final List<Vec3> positions = new ArrayList<>(4);
        final List<Float> gains = new ArrayList<>(4);
        final List<Float> occlusions = new ArrayList<>(4);
        final List<Float> pitches = new ArrayList<>(4);
        boolean reverbEnabled;
        double intervalSec = SoundDeviceData.DEFAULT_EVENT_INTERVAL;
        List<String> events = List.of();
        String fallbackId = "";
        String layer = SoundDeviceData.LAYER_GROUND;
    }

    private record DecodedPcm(String soundId, long epoch, boolean monoOnly,
                              byte[] pcm, int alFormat, int sampleRate, boolean failed) {}

    private static final class ActiveVoice {
        String soundId;
        String ownerEmitterId;
        String dim;
        boolean loop;
        boolean custom;
        boolean spatial3d;
        boolean directional;
        boolean reverbEnabled;
        boolean reverbAttached;
        boolean fadingOut;
        int alSource;
        int alFilter;
        float currentGain;
        float targetGain;
        float previewVolume = 0.9f;
        float basePitch = 1.0f;
        float lastPitch = -1.0f;
        float lastFilterHf = -1.0f;
        float lastOcclusion = 0.0f;
        float lastOnceOcc = 0.0f;
        double curX, curY, curZ;
        float dirX, dirY, dirZ;
        FieldVanillaSound vanillaInstance;
        boolean paused;
    }

    private static final class EmitterAcousticState {
        float smoothOcclusion = 0.0f;
        float targetOcclusion = 0.0f;
        long nextOccTick = 0L;
        float smoothSchedule = 1.0f;
        float smoothCrowd = 1.0f;
        float targetCrowd = 1.0f;
        float smoothAlert = 0.0f;
        float smoothNight = 0.0f;
        int lastNearbyActors = 0;
        int lastAgitatedActors = 0;
        float lastFinalGain = 0.0f;
        boolean lastUsingFallback = false;
        long nextEventTick = 0L;
        String lastEventSound = "";
    }

    private static final class MergedVoiceDemand {
        String soundId;
        boolean spatial3d;
        boolean directional;
        boolean reverbEnabled;
        float maxGain;
        float minOcclusion = 1.0f;
        double weightSum;
        double weightedX, weightedY, weightedZ;
        double weightedDirX, weightedDirY, weightedDirZ;
        double weightedPitch;
    }

    // Access-ordered LRU buffer caches bounded by both entry count and total OpenAL PCM byte budget
    private static final LinkedHashMap<String, Integer> STEREO_BUFFER_CACHE = new LinkedHashMap<>(32, 0.75f, true);
    private static final LinkedHashMap<String, Integer> MONO_BUFFER_CACHE = new LinkedHashMap<>(32, 0.75f, true);
    private static final Map<String, Long> STEREO_BUFFER_BYTES = new HashMap<>();
    private static final Map<String, Long> MONO_BUFFER_BYTES = new HashMap<>();
    private static final Set<String> NATIVE_MONO_IDS = new HashSet<>();
    private static long totalCachedPcmBytes = 0L;

    private static final Set<String> FAILED_CUSTOM = new HashSet<>();
    private static final Map<String, Long> budgetRetryAt = new HashMap<>();
    private static final Set<String> EXISTING_CUSTOM_FILES = new HashSet<>();
    private static final Set<String> MISSING_CUSTOM_FILES = new HashSet<>();
    private static final Set<String> LOADING_KEYS = ConcurrentHashMap.newKeySet();
    private static final ConcurrentLinkedQueue<DecodedPcm> READY_DECODES = new ConcurrentLinkedQueue<>();
    private static final ExecutorService DECODE_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "bustling-sound-decode");
        t.setDaemon(true);
        t.setPriority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 1));
        return t;
    });
    private static volatile long decodeEpoch = 1L;

    private static final Map<String, ActiveVoice> ACTIVE = new HashMap<>();
    private static final List<ActiveVoice> SPRINKLES = new ArrayList<>(MAX_SPRINKLE_VOICES);
    private static final Map<String, EmitterAcousticState> STATES = new HashMap<>();
    private static final Map<String, Long> CHANNEL_EVENT_NEXT_TICK = new HashMap<>();
    private static final Map<String, String> CHANNEL_LAST_EVENT = new HashMap<>();
    private static final Map<String, ChannelSprinklePool> CHANNEL_SPRINKLE_POOLS = new HashMap<>();
    private static final Map<String, Integer> LAST_POWER = new HashMap<>();
    private static final Set<String> PRESENT_IDS = new HashSet<>();
    private static final Map<String, MergedVoiceDemand> DEMANDS = new HashMap<>();
    private static final List<CrowdNavigation.ActiveActor> CACHED_ACTORS = new ArrayList<>(128);
    private static final List<CrowdNavigation.ActiveActor> LOCAL_ACTOR_SCRATCH = new ArrayList<>(32);
    private static final BlockPos.MutableBlockPos RAY_POS = new BlockPos.MutableBlockPos();
    private static final boolean[] FB_FLAG = new boolean[1];
    private static final RandomSource RNG = RandomSource.createThreadSafe();

    // Cached zone binding per sound device (invalidated cleanly when WorldSystem.allocationRevision changes)
    private static long boundZoneRevision = Long.MIN_VALUE;
    private static final Map<String, CrowdData.Emitter> BOUND_ZONES = new HashMap<>();

    // Listener-centric room acoustics (2 Hz shared 5-ray probe driving OpenAL EFX EAXReverb)
    private static long lastRoomProbeTick = -1000L;
    private static float listenerEnclosure = 0.0f;
    private static float listenerStoneRatio = 0.0f;
    private static float listenerRoomRadius = 12.0f;
    private static float smoothReverbGain = 0.0f;
    private static float smoothReverbDecay = 0.55f;
    private static float smoothReverbHf = 0.72f;
    private static float lastAppliedReverbGain = -1.0f;
    private static float lastAppliedReverbDecay = -1.0f;
    private static float lastAppliedReverbHf = -1.0f;
    private static String listenerRoomKey = "open";

    private static List<SoundEntry> cachedCatalog = List.of();
    private static long catalogLoadedAt;
    private static boolean catalogChinese;
    private static final Map<String, String> BUILTIN_LABELS = new LinkedHashMap<>();
    private static String builtinLabelLang = "";
    private static ActiveVoice previewHandle;
    private static String pendingPreviewSoundId;
    private static float pendingPreviewVolume = 0.9f;
    private static float pendingPreviewPitch = 1.0f;
    private static boolean pendingPreviewLoop;
    private static String pendingOnceEmitterId;
    private static String pendingOnceSoundId;
    private static long lastAlContext;
    private static boolean efxProbed;
    private static boolean efxAvailable;
    private static boolean efxReverbAvailable;
    private static boolean efxUseEaxReverb;
    private static int reverbEffect;
    private static int reverbSlot;
    private static long clientTickCounter;
    // Fixed: never use Long.MIN_VALUE in subtraction (clientTickCounter - Long.MIN_VALUE overflows negative!)
    private static long lastCrowdSampleTick = -1000L;

    private SoundDevicePlayer() {}

    /** Guards OpenAL calls across F3+T / audio-device reloads so stale AL IDs never delete live Minecraft audio handles. */
    private static boolean ensureAlContext() {
        long ctx;
        try {
            ctx = ALC10.alcGetCurrentContext();
        } catch (Throwable ignored) {
            ctx = 0L;
        }
        if (ctx == 0L) {
            if (lastAlContext != 0L || !STEREO_BUFFER_CACHE.isEmpty() || !MONO_BUFFER_CACHE.isEmpty() || reverbSlot != 0) {
                dropStaleAlState();
                lastAlContext = 0L;
            }
            return false;
        }
        if (lastAlContext != 0L && ctx != lastAlContext) {
            dropStaleAlState();
        }
        lastAlContext = ctx;
        if (!efxProbed) {
            efxProbed = true;
            efxAvailable = probeEfxFilter();
            efxReverbAvailable = probeAndInitEfxReverb();
        }
        return true;
    }

    private static boolean probeEfxFilter() {
        try {
            AL10.alGetError();
            int f = EXTEfx.alGenFilters();
            if (f == 0 || AL10.alGetError() != AL10.AL_NO_ERROR) return false;
            EXTEfx.alFilteri(f, EXTEfx.AL_FILTER_TYPE, EXTEfx.AL_FILTER_LOWPASS);
            boolean ok = AL10.alGetError() == AL10.AL_NO_ERROR;
            EXTEfx.alDeleteFilters(f);
            return ok;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean probeAndInitEfxReverb() {
        int eff = 0;
        int slot = 0;
        try {
            AL10.alGetError();
            eff = EXTEfx.alGenEffects();
            if (eff == 0 || AL10.alGetError() != AL10.AL_NO_ERROR) return false;
            boolean eax = true;
            EXTEfx.alEffecti(eff, EXTEfx.AL_EFFECT_TYPE, EXTEfx.AL_EFFECT_EAXREVERB);
            if (AL10.alGetError() != AL10.AL_NO_ERROR) {
                eax = false;
                EXTEfx.alEffecti(eff, EXTEfx.AL_EFFECT_TYPE, EXTEfx.AL_EFFECT_REVERB);
                if (AL10.alGetError() != AL10.AL_NO_ERROR) {
                    EXTEfx.alDeleteEffects(eff);
                    return false;
                }
            }
            slot = EXTEfx.alGenAuxiliaryEffectSlots();
            if (slot == 0 || AL10.alGetError() != AL10.AL_NO_ERROR) {
                EXTEfx.alDeleteEffects(eff);
                return false;
            }
            EXTEfx.alAuxiliaryEffectSloti(slot, EXTEfx.AL_EFFECTSLOT_EFFECT, eff);
            if (AL10.alGetError() != AL10.AL_NO_ERROR) {
                EXTEfx.alDeleteAuxiliaryEffectSlots(slot);
                EXTEfx.alDeleteEffects(eff);
                return false;
            }
            EXTEfx.alAuxiliaryEffectSlotf(slot, EXTEfx.AL_EFFECTSLOT_GAIN, 0.0f);
            reverbEffect = eff;
            reverbSlot = slot;
            efxUseEaxReverb = eax;
            lastAppliedReverbGain = -1.0f;
            lastAppliedReverbDecay = -1.0f;
            lastAppliedReverbHf = -1.0f;
            return true;
        } catch (Throwable ignored) {
            try { if (slot != 0) EXTEfx.alDeleteAuxiliaryEffectSlots(slot); } catch (Throwable ignored2) {}
            try { if (eff != 0) EXTEfx.alDeleteEffects(eff); } catch (Throwable ignored2) {}
            return false;
        }
    }

    private static boolean isSameLiveAlContext() {
        if (lastAlContext == 0L) return false;
        try {
            return ALC10.alcGetCurrentContext() == lastAlContext;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void dropStaleAlState() {
        if (previewHandle != null && previewHandle.custom) {
            previewHandle.alSource = 0;
            previewHandle.alFilter = 0;
            previewHandle = null;
        }
        ACTIVE.entrySet().removeIf(e -> {
            if (e.getValue().custom) {
                e.getValue().alSource = 0;
                e.getValue().alFilter = 0;
                return true;
            }
            return false;
        });
        for (ActiveVoice sp : SPRINKLES) {
            sp.alSource = 0;
            sp.alFilter = 0;
        }
        SPRINKLES.clear();
        STEREO_BUFFER_CACHE.clear();
        MONO_BUFFER_CACHE.clear();
        STEREO_BUFFER_BYTES.clear();
        MONO_BUFFER_BYTES.clear();
        NATIVE_MONO_IDS.clear();
        totalCachedPcmBytes = 0L;
        FAILED_CUSTOM.clear();
        budgetRetryAt.clear();
        EXISTING_CUSTOM_FILES.clear();
        MISSING_CUSTOM_FILES.clear();
        LOADING_KEYS.clear();
        READY_DECODES.clear();
        pendingPreviewSoundId = null;
        pendingOnceEmitterId = null;
        pendingOnceSoundId = null;
        efxProbed = false;
        efxAvailable = false;
        efxReverbAvailable = false;
        reverbEffect = 0;
        reverbSlot = 0;
        lastAppliedReverbGain = -1.0f;
        lastAppliedReverbDecay = -1.0f;
        lastAppliedReverbHf = -1.0f;
        decodeEpoch++;
    }

    public static Path soundsDir() {
        return FMLPaths.CONFIGDIR.get().resolve("bustling").resolve("sounds");
    }

    public static Path ensureSoundsDir() {
        Path dir = soundsDir();
        try {
            Files.createDirectories(dir);
            Path readme = dir.resolve("README_声音放置说明.txt");
            String guide = """
                    === Bustling 声场装置自定义音频目录（已与默认音效包隔离） ===
                    路径: config/bustling/sounds/

                    目录隔离说明:
                    1. 模组自带的「默认音效包」已独立封装在模组内部（游戏内切换至「默认」分栏，标记为 [默]），
                       不会混入或占用本文件夹，联机与更新时也会自动保持一致。
                    2. 本文件夹仅用于存放您自己的自定义音频（游戏内显示在「自定义」分栏，标记为 [自]）。
                    3. 支持格式: .ogg (Vorbis) 和 .wav (PCM)，建议按场景建立子文件夹分类整理。
                    4. 放入文件后，在游戏内右键声场装置，点击「刷新」即可在列表中选择并试听。
                    5. 支持区域包络 / 3D定向声锥 / 绑定辖区轮廓、隔墙闷音、自动室内混响、人流附着点缀音、日夜双轨与同频道无缝拼场。

                    === Bustling Sound Field Device Custom Audio Folder (Isolated from Built-in Pack) ===
                    - The built-in default sound pack lives inside the mod JAR (shown under the 'Pack' tab)
                      so this folder stays clean for your own .ogg (Vorbis) / .wav (PCM) files.
                    - Subfolders are supported. Click 'Refresh' in the Sound Field Device screen after adding files.
                    """;
            if (Files.notExists(readme)) {
                Files.writeString(readme, guide, StandardCharsets.UTF_8);
            }
        } catch (IOException ignored) {
        }
        return dir;
    }

    private static boolean isChineseUi() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.getLanguageManager() != null) {
                String code = mc.getLanguageManager().getSelected();
                if (code != null) return code.toLowerCase(Locale.ROOT).startsWith("zh");
            }
        } catch (Throwable ignored) {
        }
        return true;
    }

    private static boolean isSafeRelativeSoundPath(String rel) {
        if (rel == null || rel.isEmpty() || rel.length() > 160) return false;
        if (rel.startsWith("/") || rel.contains("..") || rel.contains("\\")) return false;
        String lower = rel.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".ogg") && !lower.endsWith(".wav")) return false;
        for (int i = 0; i < rel.length(); i++) {
            char c = rel.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '/' || c == '_' || c == '-' || c == '.';
            if (!ok) return false;
        }
        return true;
    }

    private static List<SoundEntry> loadBuiltinEntries() {
        boolean zh = isChineseUi();
        String langKey = zh ? "zh" : "en";
        List<SoundEntry> out = new ArrayList<>();
        Map<String, String> labels = new LinkedHashMap<>();
        try (InputStream in = SoundDevicePlayer.class.getResourceAsStream(BUILTIN_MANIFEST)) {
            if (in != null) {
                String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                JsonObject root = JsonParser.parseString(text).getAsJsonObject();
                JsonArray sounds = root.getAsJsonArray("sounds");
                if (sounds != null) {
                    for (JsonElement elem : sounds) {
                        if (!elem.isJsonObject()) continue;
                        JsonObject obj = elem.getAsJsonObject();
                        String rel = obj.has("path") ? obj.get("path").getAsString().trim() : "";
                        if (!isSafeRelativeSoundPath(rel)) continue;
                        if (SoundDevicePlayer.class.getResource(BUILTIN_PACK_ROOT + rel) == null) continue;
                        String cat = obj.has("category") ? obj.get("category").getAsString().trim() : "";
                        String catLabel = zh
                                ? (obj.has("categoryZh") ? obj.get("categoryZh").getAsString().trim() : cat)
                                : (obj.has("categoryEn") ? obj.get("categoryEn").getAsString().trim() : cat);
                        String name = zh
                                ? (obj.has("nameZh") ? obj.get("nameZh").getAsString().trim() : rel)
                                : (obj.has("nameEn") ? obj.get("nameEn").getAsString().trim() : rel);
                        String mode = obj.has("mode") ? obj.get("mode").getAsString().trim() : SoundDeviceData.MODE_LOOP;
                        if (!SoundDeviceData.MODE_ONCE.equalsIgnoreCase(mode)) mode = SoundDeviceData.MODE_LOOP;
                        String display = catLabel.isEmpty() ? name : (catLabel + " · " + name);
                        String fullId = BUILTIN_PREFIX + rel;
                        labels.put(fullId, display);
                        out.add(new SoundEntry(fullId, display, SoundSourceKind.BUILTIN, catLabel, mode));
                    }
                }
            }
        } catch (Throwable error) {
            Bustling.LOGGER.warn("[Bustling] 读取内置默认音效包清单失败: {}", error.toString());
        }
        BUILTIN_LABELS.clear();
        BUILTIN_LABELS.putAll(labels);
        builtinLabelLang = langKey;
        return out;
    }

    private static boolean hasHiddenSegment(Path relPath) {
        for (Path part : relPath) {
            String s = part.toString();
            if (s.startsWith(".") || "__MACOSX".equalsIgnoreCase(s)) return true;
        }
        return false;
    }

    public static void reloadCatalog() {
        ensureSoundsDir();
        FAILED_CUSTOM.clear();
        budgetRetryAt.clear();
        EXISTING_CUSTOM_FILES.clear();
        MISSING_CUSTOM_FILES.clear();
        List<SoundEntry> list = new ArrayList<>();
        list.addAll(loadBuiltinEntries());

        Path root = soundsDir();
        try (Stream<Path> walk = Files.walk(root, 4)) {
            List<Path> files = walk.filter(Files::isRegularFile).sorted().toList();
            for (Path p : files) {
                Path relPath = root.relativize(p);
                if (hasHiddenSegment(relPath)) continue;
                String lower = p.getFileName().toString().toLowerCase(Locale.ROOT);
                if (!lower.endsWith(".ogg") && !lower.endsWith(".wav")) continue;
                String rel = relPath.toString().replace('\\', '/');
                String label = rel;
                int dot = label.lastIndexOf('.');
                if (dot > 0) label = label.substring(0, dot);
                list.add(new SoundEntry(CUSTOM_PREFIX + rel, label, SoundSourceKind.CUSTOM, "", ""));
            }
        } catch (IOException ignored) {
        }

        List<SoundEntry> vanilla = new ArrayList<>();
        for (ResourceLocation loc : BuiltInRegistries.SOUND_EVENT.keySet()) {
            vanilla.add(new SoundEntry(loc.toString(), loc.toString(), SoundSourceKind.VANILLA, "", ""));
        }
        vanilla.sort(Comparator.comparing(SoundEntry::id));
        list.addAll(vanilla);
        cachedCatalog = List.copyOf(list);
        catalogLoadedAt = net.minecraft.Util.getMillis();
        catalogChinese = isChineseUi();
    }

    static void prepareCatalog() {
        // Re-entering the detail screen shouldn't walk the whole sounds directory every time.
        if (net.minecraft.Util.getMillis() - catalogLoadedAt >= 10000L) reloadCatalog();
        else catalog();
    }

    public static List<SoundEntry> catalog() {
        if (cachedCatalog.isEmpty() || catalogChinese != isChineseUi()) reloadCatalog();
        return cachedCatalog;
    }

    public static boolean isBuiltin(String soundId) { return soundId != null && soundId.startsWith(BUILTIN_PREFIX); }
    public static boolean isCustom(String soundId) { return soundId != null && soundId.startsWith(CUSTOM_PREFIX); }
    public static boolean isOpenAlSound(String soundId) { return isBuiltin(soundId) || isCustom(soundId); }

    /** Cached local custom file existence check (0 disk stat() syscalls per tick; cleared on reloadCatalog/clear). */
    private static boolean hasLocalCustomFile(String soundId) {
        if (!isCustom(soundId)) return true;
        if (FAILED_CUSTOM.contains(soundId) || MISSING_CUSTOM_FILES.contains(soundId)) return false;
        if (EXISTING_CUSTOM_FILES.contains(soundId)
                || STEREO_BUFFER_CACHE.containsKey(soundId)
                || MONO_BUFFER_CACHE.containsKey(soundId)) {
            return true;
        }
        String rel = soundId.substring(CUSTOM_PREFIX.length());
        Path root = soundsDir().toAbsolutePath().normalize();
        Path file = root.resolve(rel).normalize();
        boolean ok = file.startsWith(root) && Files.isRegularFile(file);
        if (ok) EXISTING_CUSTOM_FILES.add(soundId);
        else MISSING_CUSTOM_FILES.add(soundId);
        return ok;
    }

    /** Resolves primary track, seamlessly falling back to fallbackSoundId when multiplayer custom audio is absent locally. */
    static String resolvePlayableSound(String primaryId, String fallbackId, boolean[] usedFallbackOut) {
        if (usedFallbackOut != null && usedFallbackOut.length > 0) usedFallbackOut[0] = false;
        String primary = SoundDeviceData.sanitizeSoundId(primaryId);
        if (primary.isEmpty()) return "";
        if (!isCustom(primary) || hasLocalCustomFile(primary)) return primary;
        String fb = SoundDeviceData.sanitizeSoundId(fallbackId);
        if (!fb.isEmpty() && (!isCustom(fb) || hasLocalCustomFile(fb))) {
            if (usedFallbackOut != null && usedFallbackOut.length > 0) usedFallbackOut[0] = true;
            return fb;
        }
        return primary;
    }

    public static String shortLabel(String soundId) {
        if (soundId == null || soundId.isBlank()) return Texts.tr("sound_device.none");
        if (isBuiltin(soundId)) {
            String langKey = isChineseUi() ? "zh" : "en";
            if (BUILTIN_LABELS.isEmpty() || !langKey.equals(builtinLabelLang)) loadBuiltinEntries();
            String mapped = BUILTIN_LABELS.get(soundId);
            if (mapped != null && !mapped.isBlank()) return mapped;
            String rel = soundId.substring(BUILTIN_PREFIX.length());
            int dot = rel.lastIndexOf('.');
            return dot > 0 ? rel.substring(0, dot) : rel;
        }
        if (isCustom(soundId)) {
            String rel = soundId.substring(CUSTOM_PREFIX.length());
            int dot = rel.lastIndexOf('.');
            return dot > 0 ? rel.substring(0, dot) : rel;
        }
        return soundId;
    }

    /** Returns global city soundscape telemetry for SoundFieldHubScreen footer. */
    public static GlobalDiag diagnoseGlobal() {
        Minecraft mc = Minecraft.getInstance();
        String dim = (mc.level != null) ? mc.level.dimension().location().toString() : "";
        int total = 0;
        Set<String> channels = new HashSet<>();
        for (CrowdData.Emitter e : CrowdData.EMITTERS) {
            if (!SoundDeviceData.isSoundDevice(e)) continue;
            if (!dim.isEmpty() && !dim.equals(e.dim)) continue;
            total++;
            String ch = SoundDeviceData.channel(e);
            if (!ch.isEmpty()) channels.add(ch.toUpperCase(Locale.ROOT));
        }
        int revPct = efxReverbAvailable ? Compat1201.clamp((int) Math.round((smoothReverbGain / 0.36f) * 100.0f), 0, 100) : 0;
        return new GlobalDiag(total, channels.size(), ACTIVE.size(), MAX_ACTIVE_LOOP_VOICES, revPct, listenerRoomKey);
    }

    /** Returns live aggregated diagnostics for an entire shared channel (e.g. Channel A = A1 + A2 + A3). */
    public static ChannelDiag diagnoseChannel(String channel) {
        Minecraft mc = Minecraft.getInstance();
        String dim = (mc.level != null) ? mc.level.dimension().location().toString() : "";
        String ch = SoundDeviceData.sanitizeChannel(channel);
        List<CrowdData.Emitter> members = SoundDeviceData.channelMembers(CrowdData.EMITTERS, dim.isEmpty() ? null : dim, ch);
        return diagnoseChannel(ch, members);
    }

    static ChannelDiag diagnoseChannel(String ch, List<CrowdData.Emitter> members) {
        if (members.isEmpty()) {
            return new ChannelDiag(ch, 0, 0, 0, 0, listenerRoomKey, 0, 0, "empty", false);
        }
        float maxGain = 0.0f;
        float minOcc = 1.0f;
        boolean anyOcc = false;
        int maxActors = 0;
        int maxAgitated = 0;
        boolean anyReverb = false;
        boolean anyFallback = false;
        String firstMute = "";
        for (CrowdData.Emitter e : members) {
            if (SoundDeviceData.reverbEnabled(e)) anyReverb = true;
            EmitterAcousticState st = STATES.get(e.id);
            if (st != null) {
                if (st.lastFinalGain > maxGain) maxGain = st.lastFinalGain;
                if (st.lastFinalGain > 0.001f) {
                    if (st.smoothOcclusion < minOcc) minOcc = st.smoothOcclusion;
                    anyOcc = true;
                }
                if (st.lastNearbyActors > maxActors) maxActors = st.lastNearbyActors;
                if (st.lastAgitatedActors > maxAgitated) maxAgitated = st.lastAgitatedActors;
                if (st.lastUsingFallback) anyFallback = true;
            }
        }
        // The live status wins. Computing a mute reason must not recount every peer per node.
        if (maxGain <= 0.001f) {
            Minecraft mc = Minecraft.getInstance();
            for (CrowdData.Emitter e : members) {
                firstMute = muteReason(mc, e);
                if (!firstMute.isEmpty()) break;
            }
        }
        int gainPct = Compat1201.clamp((int) Math.round(maxGain * 100.0f), 0, 100);
        int occPct = anyOcc ? Compat1201.clamp((int) Math.round(minOcc * 100.0f), 0, 100) : 0;
        int revPct = (anyReverb && efxReverbAvailable)
                ? Compat1201.clamp((int) Math.round((smoothReverbGain / 0.36f) * 100.0f), 0, 100) : 0;
        String status = maxGain > 0.001f ? "live" : (firstMute.isEmpty() ? "idle" : firstMute);
        return new ChannelDiag(ch, members.size(), gainPct, occPct, revPct, listenerRoomKey, maxActors, maxAgitated, status, anyFallback);
    }

    /** Returns live acoustic diagnostics for SoundDeviceScreen without side effects. */
    public static LiveDiag diagnose(CrowdData.Emitter emitter) {
        if (emitter == null || !SoundDeviceData.isSoundDevice(emitter)) {
            return new LiveDiag(0, 0, 0, "open", 0, 0, 0, "", "", false);
        }
        Minecraft mc = Minecraft.getInstance();
        String channel = SoundDeviceData.channel(emitter);
        int peers = 0;
        if (!channel.isEmpty()) {
            for (CrowdData.Emitter other : CrowdData.EMITTERS) {
                if (SoundDeviceData.isSoundDevice(other) && emitter.dim != null && emitter.dim.equals(other.dim)
                        && channel.equalsIgnoreCase(SoundDeviceData.channel(other))) {
                    peers++;
                }
            }
        }
        CrowdData.Emitter zone = SoundDeviceData.SPACE_ZONE.equals(SoundDeviceData.spaceMode(emitter))
                ? boundZoneFor(emitter) : null;
        String zoneId = zone == null ? "" : (zone.id == null ? "" : zone.id);
        EmitterAcousticState st = STATES.get(emitter.id);

        String muteKey = muteReason(mc, emitter);
        int gainPct = st == null ? 0 : Compat1201.clamp((int) Math.round(st.lastFinalGain * 100.0f), 0, 100);
        int occPct = st == null ? 0 : Compat1201.clamp((int) Math.round(st.smoothOcclusion * 100.0f), 0, 100);
        int revPct = (SoundDeviceData.reverbEnabled(emitter) && efxReverbAvailable)
                ? Compat1201.clamp((int) Math.round((smoothReverbGain / 0.36f) * 100.0f), 0, 100) : 0;
        int near = st == null ? 0 : st.lastNearbyActors;
        int agi = st == null ? 0 : st.lastAgitatedActors;
        boolean fb = st != null && st.lastUsingFallback;
        return new LiveDiag(gainPct, occPct, revPct, listenerRoomKey, near, agi, peers, zoneId, muteKey, fb);
    }

    private static String muteReason(Minecraft mc, CrowdData.Emitter emitter) {
        String muteKey = "";
        String mainId = SoundDeviceData.sanitizeSoundId(emitter.soundId);
        String nightId = SoundDeviceData.nightSoundId(emitter);
        if (mainId.isEmpty() && nightId.isEmpty() && SoundDeviceData.eventSounds(emitter).isEmpty()) {
            muteKey = "no_sound";
        } else if (!emitter.enabled) {
            muteKey = "disabled";
        } else if (Boolean.TRUE.equals(emitter.redstoneControlled) && emitter.redstonePower <= 0) {
            muteKey = "redstone_off";
        } else if (mc.level != null && mc.player != null) {
            if (!mc.level.dimension().location().toString().equals(emitter.dim)) {
                muteKey = "other_dim";
            } else {
                float sched = SoundDeviceData.scheduleTarget(emitter.soundSchedule,
                        mc.level.getDayTime(), mc.level.isRaining(), mc.level.isThundering());
                if (sched <= 0.001f) {
                    muteKey = "schedule_off";
                } else {
                    Vec3 pos = worldPos(mc.level, emitter);
                    if (computeWorldGain(mc, emitter, pos, false) <= 0.001f) {
                        muteKey = "out_of_range";
                    }
                }
            }
        }

        return muteKey;
    }

    /** Finds the tightest enclosing Region, Path, or Jurisdiction around a Sound Field Device (cached per allocationRevision). */
    static CrowdData.Emitter boundZoneFor(CrowdData.Emitter soundDevice) {
        if (soundDevice == null || soundDevice.a == null || soundDevice.a.length < 3) return null;
        long rev = WorldSystem.allocationRevision();
        if (rev != boundZoneRevision) {
            boundZoneRevision = rev;
            BOUND_ZONES.clear();
        }
        if (BOUND_ZONES.containsKey(soundDevice.id)) {
            return BOUND_ZONES.get(soundDevice.id);
        }
        double sx = soundDevice.a[0], sz = soundDevice.a[2];
        CrowdData.Emitter bestLocal = null;
        double bestLocalArea = Double.POSITIVE_INFINITY;
        CrowdData.Emitter bestDistrict = null;
        double bestDistrictArea = Double.POSITIVE_INFINITY;
        for (CrowdData.Emitter row : CrowdData.EMITTERS) {
            if (row == null || row == soundDevice || !soundDevice.dim.equals(row.dim)) continue;
            if (SoundDeviceData.isAnyDevice(row) || InfoPoints.isPoint(row) || NodeGeometry.inverted(row)) continue;
            if (JurisdictionZones.isJurisdiction(row)) {
                if (row.polygon != null && row.polygon.size() >= 3 && pointInPolygonXZ(row.polygon, sx, sz)) {
                    double area = polygonArea(row.polygon);
                    if (area < bestDistrictArea) {
                        bestDistrictArea = area;
                        bestDistrict = row;
                    }
                }
            } else if (row.isRegion() || row.isLine()) {
                if (PathBranches.insideHome(row, sx, sz, 0.2)) {
                    double area = layoutFootprintArea(row);
                    if (area < bestLocalArea) {
                        bestLocalArea = area;
                        bestLocal = row;
                    }
                }
            }
        }
        CrowdData.Emitter chosen = bestLocal != null ? bestLocal : bestDistrict;
        BOUND_ZONES.put(soundDevice.id, chosen);
        return chosen;
    }

    private static double polygonArea(List<double[]> poly) {
        double sum = 0.0;
        int n = poly.size();
        for (int i = 0; i < n; i++) {
            double[] a = poly.get(i), b = poly.get((i + 1) % n);
            sum += a[0] * b[2] - b[0] * a[2];
        }
        return Math.abs(sum) * 0.5;
    }

    private static double layoutFootprintArea(CrowdData.Emitter row) {
        if (row.polygon != null && row.polygon.size() >= 3) return polygonArea(row.polygon);
        if (row.isLine()) return Math.max(1.0, row.pathLength() * Math.max(1.0, row.width));
        if (row.a != null && row.b != null) {
            return Math.max(1.0, Math.abs(row.b[0] - row.a[0]) * Math.abs(row.b[2] - row.a[2]));
        }
        return 100.0;
    }

    /** Pure math spatial attenuation factor (0..1) for envelope, point3d, or bound zone mode (unit-testable & O(1)). */
    static float computeSpatialAttenuation(String spaceMode, double dist, double radius, double zoneEdgeDist, double verticalDelta) {
        if (radius <= 0.01) return 0.0f;
        if (SoundDeviceData.SPACE_ZONE.equals(spaceMode) && zoneEdgeDist >= 0.0) {
            double feather = Compat1201.clamp(radius * 0.30, 4.0, 18.0);
            if (zoneEdgeDist >= feather) return 0.0f;
            double hFactor;
            if (zoneEdgeDist <= 0.001) {
                hFactor = 1.0;
            } else {
                double u = Compat1201.clamp(1.0 - zoneEdgeDist / feather, 0.0, 1.0);
                hFactor = u * u * (3.0 - 2.0 * u);
            }
            double vMax = Math.max(14.0, radius * 0.65);
            double vFactor = verticalDelta <= 10.0 ? 1.0
                    : Compat1201.clamp(1.0 - (verticalDelta - 10.0) / Math.max(4.0, vMax - 10.0), 0.0, 1.0);
            return (float) (hFactor * vFactor);
        }
        if (dist >= radius) return 0.0f;
        if (SoundDeviceData.SPACE_POINT3D.equals(spaceMode)) {
            double t = Compat1201.clamp(1.0 - dist / radius, 0.0, 1.0);
            return (float) Math.pow(t, 1.35);
        }
        // Smooth plateau ambient envelope: flat 100% inside inner 45% radius so walking under the lantern never blasts!
        double plateau = radius * 0.45;
        if (dist <= plateau) return 1.0f;
        double u = Compat1201.clamp((radius - dist) / Math.max(0.01, radius - plateau), 0.0, 1.0);
        return (float) (u * u * (3.0 - 2.0 * u));
    }

    private static double distanceToBoundZoneXZ(CrowdData.Emitter zone, double x, double z) {
        if (zone == null) return -1.0;
        if (JurisdictionZones.isJurisdiction(zone)) {
            if (zone.polygon == null || zone.polygon.size() < 3) return -1.0;
            if (pointInPolygonXZ(zone.polygon, x, z)) return 0.0;
            return Math.sqrt(distanceSqToPolygonXZ(zone.polygon, x, z));
        }
        if (PathBranches.insideHome(zone, x, z, 0.1)) return 0.0;
        return Math.sqrt(PathBranches.homeDistanceSq(zone, x, z, 0.1));
    }

    private static boolean pointInPolygonXZ(List<double[]> poly, double x, double z) {
        boolean inside = false;
        int n = poly.size();
        for (int i = 0, j = n - 1; i < n; j = i++) {
            double xi = poly.get(i)[0], zi = poly.get(i)[2];
            double xj = poly.get(j)[0], zj = poly.get(j)[2];
            boolean intersect = ((zi > z) != (zj > z))
                    && (x < (xj - xi) * (z - zi) / ((zj - zi) == 0.0 ? 1e-12 : (zj - zi)) + xi);
            if (intersect) inside = !inside;
        }
        return inside;
    }

    private static double distanceSqToPolygonXZ(List<double[]> poly, double x, double z) {
        double best = Double.POSITIVE_INFINITY;
        int n = poly.size();
        for (int i = 0; i < n; i++) {
            double[] a = poly.get(i), b = poly.get((i + 1) % n);
            double abx = b[0] - a[0], abz = b[2] - a[2];
            double len2 = abx * abx + abz * abz;
            double t = len2 < 1e-8 ? 0.0 : Compat1201.clamp(((x - a[0]) * abx + (z - a[2]) * abz) / len2, 0.0, 1.0);
            double px = a[0] + abx * t, pz = a[2] + abz * t;
            double d2 = (x - px) * (x - px) + (z - pz) * (z - pz);
            if (d2 < best) best = d2;
        }
        return best;
    }

    /** 2 Hz shared 5-ray listener probe (+Y, ±X, ±Z) estimating room enclosure, wood-vs-stone material, and EFX reverb. */
    private static void probeListenerRoom(ClientLevel level, Vec3 eye) {
        if (level == null || eye == null) return;
        int[][] dirs = {{0, 1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}};
        int[] maxSteps = {14, 10, 10, 10, 10};
        int hits = 0;
        int ceilingHit = 0;
        float stoneHits = 0.0f;
        float woodHits = 0.0f;
        float distSum = 0.0f;

        for (int d = 0; d < dirs.length; d++) {
            int dx = dirs[d][0], dy = dirs[d][1], dz = dirs[d][2];
            int lim = maxSteps[d];
            boolean hit = false;
            for (int step = 1; step <= lim; step++) {
                int bx = (int) Math.floor(eye.x + dx * step);
                int by = (int) Math.floor(eye.y + dy * step);
                int bz = (int) Math.floor(eye.z + dz * step);
                RAY_POS.set(bx, by, bz);
                if (!level.hasChunkAt(RAY_POS)) break;
                BlockState st = level.getBlockState(RAY_POS);
                if (st.isAir() || !st.blocksMotion()) continue;
                if (st.getBlock() instanceof DoorBlock && Boolean.TRUE.equals(st.getValue(DoorBlock.OPEN))) continue;
                if (st.getBlock() instanceof TrapDoorBlock && Boolean.TRUE.equals(st.getValue(TrapDoorBlock.OPEN))) continue;
                if (st.is(BlockTags.LEAVES) || st.is(BlockTags.FENCES) || st.getBlock() instanceof IronBarsBlock) continue;
                hit = true;
                hits++;
                if (d == 0) ceilingHit = 1;
                distSum += step;
                if (st.is(BlockTags.PLANKS) || st.is(BlockTags.LOGS) || st.is(BlockTags.WOOL) || st.is(BlockTags.WOODEN_SLABS)) {
                    woodHits += 1.0f;
                } else {
                    stoneHits += 1.0f;
                }
                break;
            }
            if (!hit) distSum += lim;
        }

        // Ceiling matters heavily for perceived indoor reverb vs outdoor alleyways
        float enc = (ceilingHit * 0.44f) + ((hits - ceilingHit) / 4.0f) * 0.56f;
        listenerEnclosure = Compat1201.clamp(enc, 0.0f, 1.0f);
        listenerRoomRadius = distSum / dirs.length;
        float matTotal = stoneHits + woodHits;
        listenerStoneRatio = matTotal > 0.01f ? (stoneHits / matTotal) : 0.0f;

        if (listenerEnclosure < 0.28f) {
            listenerRoomKey = "open";
        } else if (ceilingHit == 0) {
            listenerRoomKey = "courtyard";
        } else if (listenerStoneRatio >= 0.60f) {
            listenerRoomKey = listenerRoomRadius >= 5.5f ? "hall" : "stone";
        } else {
            listenerRoomKey = "wood";
        }
    }

    /** Updates shared OpenAL EFX EAXReverb slot smoothly from listener room metrics. */
    private static void updateGlobalReverb(boolean anyReverbActive, boolean paused) {
        if (!efxReverbAvailable || reverbEffect == 0 || reverbSlot == 0 || !isSameLiveAlContext()) return;
        float targetGain = (!anyReverbActive || paused || listenerEnclosure < 0.22f)
                ? 0.0f
                : Compat1201.clamp((listenerEnclosure - 0.18f) * (0.28f + 0.14f * listenerStoneRatio), 0.0f, 0.36f);
        float sizeNorm = Compat1201.clamp((listenerRoomRadius - 2.0f) / 10.0f, 0.0f, 1.0f);
        float targetDecay = 0.45f + sizeNorm * (0.65f + 1.05f * listenerStoneRatio); // 0.45s cozy wood -> 2.15s stone hall
        float targetHf = 0.42f + 0.42f * listenerStoneRatio; // Wood absorbs highs, stone reflects highs

        smoothReverbGain += (targetGain - smoothReverbGain) * 0.14f;
        smoothReverbDecay += (targetDecay - smoothReverbDecay) * 0.12f;
        smoothReverbHf += (targetHf - smoothReverbHf) * 0.12f;
        if (smoothReverbGain < 0.004f && targetGain == 0.0f) smoothReverbGain = 0.0f;

        if (Math.abs(smoothReverbGain - lastAppliedReverbGain) < 0.012f
                && Math.abs(smoothReverbDecay - lastAppliedReverbDecay) < 0.04f
                && Math.abs(smoothReverbHf - lastAppliedReverbHf) < 0.03f) {
            return;
        }
        lastAppliedReverbGain = smoothReverbGain;
        lastAppliedReverbDecay = smoothReverbDecay;
        lastAppliedReverbHf = smoothReverbHf;
        try {
            if (efxUseEaxReverb) {
                EXTEfx.alEffectf(reverbEffect, EXTEfx.AL_EAXREVERB_DECAY_TIME, Compat1201.clamp(smoothReverbDecay, 0.1f, 3.5f));
                EXTEfx.alEffectf(reverbEffect, EXTEfx.AL_EAXREVERB_GAIN, Compat1201.clamp(smoothReverbGain, 0.0f, 0.45f));
                EXTEfx.alEffectf(reverbEffect, EXTEfx.AL_EAXREVERB_GAINHF, Compat1201.clamp(smoothReverbHf, 0.15f, 0.95f));
                EXTEfx.alEffectf(reverbEffect, EXTEfx.AL_EAXREVERB_DIFFUSION, 0.85f);
                EXTEfx.alEffectf(reverbEffect, EXTEfx.AL_EAXREVERB_DENSITY, 0.85f);
            } else {
                EXTEfx.alEffectf(reverbEffect, EXTEfx.AL_REVERB_DECAY_TIME, Compat1201.clamp(smoothReverbDecay, 0.1f, 3.5f));
                EXTEfx.alEffectf(reverbEffect, EXTEfx.AL_REVERB_GAIN, Compat1201.clamp(smoothReverbGain, 0.0f, 0.45f));
                EXTEfx.alEffectf(reverbEffect, EXTEfx.AL_REVERB_GAINHF, Compat1201.clamp(smoothReverbHf, 0.15f, 0.95f));
            }
            // Re-assign effect to slot so OpenAL Soft latches updated parameters
            EXTEfx.alAuxiliaryEffectSloti(reverbSlot, EXTEfx.AL_EFFECTSLOT_EFFECT, reverbEffect);
            EXTEfx.alAuxiliaryEffectSlotf(reverbSlot, EXTEfx.AL_EFFECTSLOT_GAIN, smoothReverbGain > 0.004f ? 1.0f : 0.0f);
        } catch (Throwable ignored) {
        }
    }

    /** Lightweight block-grid occlusion ray (max 16 samples, zero allocations) measuring solid walls/doors along line of sight. */
    private static float sampleWallOcclusion(ClientLevel level, Vec3 from, Vec3 to) {
        if (level == null) return 0.0f;
        double dx = to.x - from.x, dy = to.y - from.y, dz = to.z - from.z;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist <= 1.35) return 0.0f;
        int steps = Compat1201.clamp((int) Math.ceil(dist * 1.15), 2, 16);
        double occ = 0.0;
        int lastBx = Integer.MIN_VALUE, lastBy = Integer.MIN_VALUE, lastBz = Integer.MIN_VALUE;
        for (int i = 1; i < steps; i++) {
            double t = i / (double) steps;
            double sx = from.x + dx * t;
            double sy = from.y + dy * t;
            double sz = from.z + dz * t;
            // Skip immediate 0.65m around the emitter block itself so the lantern doesn't self-occlude
            if (dist * (1.0 - t) < 0.65) continue;
            int bx = (int) Math.floor(sx), by = (int) Math.floor(sy), bz = (int) Math.floor(sz);
            if (bx == lastBx && by == lastBy && bz == lastBz) continue;
            lastBx = bx; lastBy = by; lastBz = bz;
            RAY_POS.set(bx, by, bz);
            if (!level.hasChunkAt(RAY_POS)) continue;
            BlockState st = level.getBlockState(RAY_POS);
            if (st.isAir() || !st.blocksMotion()) continue;
            if (st.getBlock() instanceof DoorBlock && Boolean.TRUE.equals(st.getValue(DoorBlock.OPEN))) continue;
            if (st.getBlock() instanceof TrapDoorBlock && Boolean.TRUE.equals(st.getValue(TrapDoorBlock.OPEN))) continue;
            if (st.is(BlockTags.LEAVES) || st.is(BlockTags.FENCES) || st.getBlock() instanceof IronBarsBlock || !st.canOcclude()) {
                occ += 0.08;
            } else if (st.is(BlockTags.PLANKS) || st.is(BlockTags.WOODEN_DOORS) || st.is(BlockTags.WOOL)) {
                occ += 0.28;
            } else {
                occ += 0.44;
            }
            if (occ >= 1.0) return 1.0f;
        }
        return (float) Compat1201.clamp(occ, 0.0, 1.0);
    }

    /** Samples an immersive 3D sprinkle origin: attached to a live nearby crowd actor, inside the bound zone/path, or layered around anchor. */
    private static Vec3 sampleSprinkleOrigin(CrowdData.Emitter emitter, CrowdData.Emitter boundZone,
                                             Vec3 devicePos, Vec3 listener,
                                             List<CrowdNavigation.ActiveActor> localActors, String layer) {
        boolean highOnly = SoundDeviceData.LAYER_HIGH.equals(layer);
        boolean pickHigh = highOnly || (SoundDeviceData.LAYER_MIXED.equals(layer) && RNG.nextBoolean());

        // 1. Crowd-attached ground sprinkle: sound literally comes from a living pedestrian / guard / rider!
        if (!pickHigh && SoundDeviceData.crowdLinked(emitter) && localActors != null && !localActors.isEmpty()) {
            CrowdNavigation.ActiveActor picked = localActors.get(RNG.nextInt(localActors.size()));
            // Prefer closer actors when many exist
            for (int tries = 0; tries < 3; tries++) {
                CrowdNavigation.ActiveActor cand = localActors.get(RNG.nextInt(localActors.size()));
                double dCand = (cand.x() - listener.x) * (cand.x() - listener.x) + (cand.z() - listener.z) * (cand.z() - listener.z);
                double dCur = (picked.x() - listener.x) * (picked.x() - listener.x) + (picked.z() - listener.z) * (picked.z() - listener.z);
                if (dCand > 4.0 && (dCur <= 4.0 || dCand < dCur)) picked = cand;
            }
            return new Vec3(picked.x(), picked.y() + Math.max(1.0, picked.height() * 0.72), picked.z());
        }

        double yOff = pickHigh ? (4.5 + RNG.nextDouble() * 6.0) : (0.3 + RNG.nextDouble() * 1.6);

        // 2. Zone-contour sampling: distribute organically along bound street path or inside plaza polygon
        if (SoundDeviceData.SPACE_ZONE.equals(SoundDeviceData.spaceMode(emitter)) && boundZone != null) {
            if (boundZone.isLine() && boundZone.path != null && boundZone.path.size() >= 2) {
                int seg = RNG.nextInt(boundZone.path.size() - 1);
                double[] a = boundZone.path.get(seg), b = boundZone.path.get(seg + 1);
                double t = RNG.nextDouble();
                double sx = a[0] + (b[0] - a[0]) * t;
                double sy = a[1] + (b[1] - a[1]) * t;
                double sz = a[2] + (b[2] - a[2]) * t;
                double dx = b[0] - a[0], dz = b[2] - a[2];
                double len = Math.hypot(dx, dz);
                if (len > 0.05) {
                    double lat = (RNG.nextDouble() - 0.5) * Math.max(1.0, boundZone.width);
                    sx += (-dz / len) * lat;
                    sz += (dx / len) * lat;
                }
                // Keep audible by pulling overly distant segments toward listener along the street direction
                double dist = Math.hypot(sx - listener.x, sz - listener.z);
                if (dist > 22.0) {
                    double pull = 18.0 / dist;
                    sx = listener.x + (sx - listener.x) * pull;
                    sz = listener.z + (sz - listener.z) * pull;
                }
                return new Vec3(sx, sy + yOff, sz);
            }
            if (boundZone.polygon != null && boundZone.polygon.size() >= 3) {
                double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
                double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
                for (double[] pt : boundZone.polygon) {
                    if (pt[0] < minX) minX = pt[0];
                    if (pt[0] > maxX) maxX = pt[0];
                    if (pt[2] < minZ) minZ = pt[2];
                    if (pt[2] > maxZ) maxZ = pt[2];
                }
                // Clamp sampling window around listener so large districts still produce nearby spatial ambience
                double loX = Math.max(minX, listener.x - 22.0), hiX = Math.min(maxX, listener.x + 22.0);
                double loZ = Math.max(minZ, listener.z - 22.0), hiZ = Math.min(maxZ, listener.z + 22.0);
                if (hiX > loX && hiZ > loZ) {
                    for (int tries = 0; tries < 8; tries++) {
                        double sx = loX + RNG.nextDouble() * (hiX - loX);
                        double sz = loZ + RNG.nextDouble() * (hiZ - loZ);
                        if (pointInPolygonXZ(boundZone.polygon, sx, sz)) {
                            return new Vec3(sx, devicePos.y + yOff, sz);
                        }
                    }
                }
            }
        }

        // 3. Fallback radial distribution around lantern (or listener in zone mode)
        double rad = SoundDeviceData.radius(emitter);
        double ang = RNG.nextDouble() * Math.PI * 2.0;
        double offR = Math.min(18.0, rad * (0.18 + RNG.nextDouble() * 0.50));
        Vec3 anchor = SoundDeviceData.SPACE_ZONE.equals(SoundDeviceData.spaceMode(emitter)) ? listener : devicePos;
        return new Vec3(anchor.x + Math.cos(ang) * offR, anchor.y + yOff, anchor.z + Math.sin(ang) * offR);
    }

    public static void onRedstonePowerChanged(CrowdData.Emitter emitter, int prevPower, int newPower) {
        if (emitter == null || !SoundDeviceData.isSoundDevice(emitter)) return;
        LAST_POWER.put(emitter.id, newPower);
        if (!SoundDeviceData.isLoop(emitter)) {
            if (prevPower <= 0 && newPower > 0) {
                triggerOnce(emitter);
            } else if (newPower <= 0) {
                fadeOutVoice("once:" + emitter.id);
            }
        }
    }

    /** Manually triggers a single playback on a Sound Field Device (used by Once mode & UI trigger button). */
    public static void triggerOnce(CrowdData.Emitter emitter) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || emitter == null) return;
        String soundId = resolvePlayableSound(emitter.soundId, SoundDeviceData.fallbackSoundId(emitter), null);
        if (soundId.isEmpty()) return;
        String dim = mc.level.dimension().location().toString();
        if (!dim.equals(emitter.dim)) return;
        Vec3 pos = worldPos(mc.level, emitter);
        float gain = computeWorldGain(mc, emitter, pos, true);
        if (gain <= 0.001f) return;
        boolean spatial3d = SoundDeviceData.SPACE_POINT3D.equals(SoundDeviceData.spaceMode(emitter));
        boolean directional = spatial3d && SoundDeviceData.directionalEnabled(emitter);
        float[] dirVec = SoundDeviceData.mountDirectionVector(emitter.soundMount);
        float occ = SoundDeviceData.occlusionEnabled(emitter)
                ? (SoundDeviceData.SPACE_ZONE.equals(SoundDeviceData.spaceMode(emitter))
                    ? listenerEnclosure * 0.45f
                    : sampleWallOcclusion(mc.level, mc.player.getEyePosition(), pos))
                : 0.0f;
        float pitch = SoundDeviceData.effectivePitch(emitter);
        boolean reverb = SoundDeviceData.reverbEnabled(emitter);
        String key = "once:" + emitter.id;
        stopVoice(key);
        ActiveVoice handle = startVoice(mc, soundId, false, spatial3d, directional, reverb, false,
                pos.x, pos.y, pos.z, dirVec[0], dirVec[1], dirVec[2], gain, occ, pitch);
        if (handle != null) {
            handle.ownerEmitterId = emitter.id;
            handle.dim = dim;
            handle.lastOnceOcc = occ;
            ACTIVE.put(key, handle);
            if (emitter.id.equals(pendingOnceEmitterId)) {
                pendingOnceEmitterId = null;
                pendingOnceSoundId = null;
            }
        } else if (isOpenAlSound(soundId) && LOADING_KEYS.contains((spatial3d ? "m:" : "s:") + soundId)) {
            // Replay cleanly as soon as async decode finishes so first ring on uncached bell/horn never drops
            pendingOnceEmitterId = emitter.id;
            pendingOnceSoundId = soundId;
        }
    }

    public static boolean isPreviewing() {
        if (pendingPreviewSoundId != null) return true;
        if (previewHandle == null) return false;
        if (previewHandle.custom) {
            if (!ensureAlContext() || previewHandle == null || previewHandle.alSource == 0) return false;
            int state = AL10.alGetSourcei(previewHandle.alSource, AL10.AL_SOURCE_STATE);
            if (state != AL10.AL_PLAYING && state != AL10.AL_PAUSED) {
                stopPreview();
                return false;
            }
            return true;
        }
        if (previewHandle.vanillaInstance == null || previewHandle.vanillaInstance.isStopped()) {
            previewHandle = null;
            return false;
        }
        return true;
    }

    public static void togglePreview(String soundId, float volume, boolean loop) {
        togglePreview(soundId, volume, loop, 1.0f);
    }

    public static void togglePreview(String soundId, float volume, boolean loop, float pitch) {
        if (isPreviewing()) {
            stopPreview();
            return;
        }
        startPreview(soundId, volume, loop, pitch);
    }

    public static void startPreview(String soundId, float volume, boolean loop) {
        startPreview(soundId, volume, loop, 1.0f);
    }

    public static void startPreview(String soundId, float volume, boolean loop, float pitch) {
        stopPreview();
        Minecraft mc = Minecraft.getInstance();
        String clean = SoundDeviceData.sanitizeSoundId(soundId);
        if (clean.isEmpty()) return;
        float vol = Compat1201.clamp(volume, 0.05f, 1.0f);
        float p = Compat1201.clamp(pitch, (float) SoundDeviceData.MIN_PITCH, (float) SoundDeviceData.MAX_PITCH);
        ActiveVoice handle = startVoice(mc, clean, loop, false, false, false, true,
                0, 0, 0, 0, 1, 0, vol, 0.0f, p);
        if (handle != null) {
            handle.previewVolume = vol;
            previewHandle = handle;
        } else if (isOpenAlSound(clean) && LOADING_KEYS.contains("s:" + clean)) {
            pendingPreviewSoundId = clean;
            pendingPreviewVolume = vol;
            pendingPreviewPitch = p;
            pendingPreviewLoop = loop;
        }
    }

    public static void stopPreview() {
        pendingPreviewSoundId = null;
        if (previewHandle != null) {
            disposeHandle(previewHandle);
            previewHandle = null;
        }
    }

    private static Vec3 worldPos(ClientLevel level, CrowdData.Emitter emitter) {
        var frame = SablePlots.frame(level, emitter, true);
        Vec3 pos = new Vec3(emitter.a[0], emitter.a[1] - 0.5, emitter.a[2]);
        return frame == null ? pos : frame.toWorld(pos);
    }

    private static float computeWorldGain(Minecraft mc, CrowdData.Emitter emitter, Vec3 pos, boolean ignoreRedstoneIfUnpowered) {
        float effVol = SoundDeviceData.effectiveVolume(emitter);
        if (effVol <= 0.001f) {
            if (ignoreRedstoneIfUnpowered && !Boolean.TRUE.equals(emitter.redstoneControlled)) {
                effVol = (float) SoundDeviceData.baseVolume(emitter);
            } else {
                return 0.0f;
            }
        }
        Vec3 listener = mc.player.getEyePosition();
        String space = SoundDeviceData.spaceMode(emitter);
        double radius = SoundDeviceData.radius(emitter);
        double dist = listener.distanceTo(pos);
        double zoneDist = -1.0;
        if (SoundDeviceData.SPACE_ZONE.equals(space)) {
            CrowdData.Emitter zone = boundZoneFor(emitter);
            if (zone != null) {
                zoneDist = distanceToBoundZoneXZ(zone, listener.x, listener.z);
            }
        }
        float spatial = computeSpatialAttenuation(space, dist, radius, zoneDist, Math.abs(listener.y - pos.y));
        return effVol * spatial;
    }

    static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            SoundDeviceClient.clearSession();
            if (!ACTIVE.isEmpty() || !SPRINKLES.isEmpty() || previewHandle != null || !LAST_POWER.isEmpty()
                    || pendingPreviewSoundId != null) clear();
            return;
        }
        clientTickCounter++;
        boolean alReady = ensureAlContext();
        if (alReady) {
            drainDecodedBuffers(mc);
        }
        boolean paused = mc.isPaused();
        if (previewHandle != null) {
            updatePreview(mc, paused);
        }
        // Clean finished 3D event sprinkles
        for (Iterator<ActiveVoice> it = SPRINKLES.iterator(); it.hasNext(); ) {
            ActiveVoice sp = it.next();
            if (isFinished(sp)) {
                disposeHandle(sp);
                it.remove();
            } else if (paused && !sp.paused && sp.custom && sp.alSource != 0 && isSameLiveAlContext()) {
                AL10.alSourcePause(sp.alSource);
                sp.paused = true;
            } else if (!paused && sp.paused && sp.custom && sp.alSource != 0 && isSameLiveAlContext()) {
                AL10.alSourcePlay(sp.alSource);
                sp.paused = false;
            }
        }

        // Auto-assign build channel (A..H), sequential node index (A1/A2/B1...), and inherit shared channel config on newly placed lanterns!
        SoundDeviceClient.processPendingPlacements(mc.level);
        if (CrowdData.EMITTERS.isEmpty() && ACTIVE.isEmpty() && LAST_POWER.isEmpty()) return;

        boolean masterMuted = scaledMasterAmbient(mc, 1.0f) <= 0.001f;
        String dim = mc.level.dimension().location().toString();
        Vec3 listener = mc.player.getEyePosition();
        long dayTime = mc.level.getDayTime();
        boolean raining = mc.level.isRaining();
        boolean thundering = mc.level.isThundering();
        long simTick = CrowdNavigation.currentSimulationTick();

        boolean needRoomProbe = !paused && !masterMuted && (lastRoomProbeTick < 0L || clientTickCounter - lastRoomProbeTick >= 10L);

        // Fixed Long.MIN_VALUE bug: 2 Hz single-pass crowd sampling now actually executes!
        boolean needCrowdSample = (lastCrowdSampleTick < 0L || clientTickCounter - lastCrowdSampleTick >= 10L);
        boolean actorsCollectedThisTick = false;

        PRESENT_IDS.clear();
        DEMANDS.clear();
        CHANNEL_SPRINKLE_POOLS.clear();
        int occlusionRaysBudget = MAX_OCCLUSION_RAYS_PER_CYCLE;
        int prewarmBudget = 1;
        boolean anyReverbActive = false;

        for (CrowdData.Emitter emitter : CrowdData.EMITTERS) {
            if (!SoundDeviceData.isSoundDevice(emitter) || emitter.a == null || emitter.a.length != 3) continue;
            PRESENT_IDS.add(emitter.id);
            boolean sameDim = dim.equals(emitter.dim);
            if (needRoomProbe && sameDim) {
                probeListenerRoom(mc.level, listener);
                lastRoomProbeTick = clientTickCounter;
                needRoomProbe = false;
            }
            String fallbackId = SoundDeviceData.fallbackSoundId(emitter);
            String mainId = resolvePlayableSound(emitter.soundId, fallbackId, FB_FLAG);
            boolean usedFallback = FB_FLAG[0];
            String nightId = resolvePlayableSound(SoundDeviceData.nightSoundId(emitter), fallbackId, null);
            String alertId = resolvePlayableSound(SoundDeviceData.alertSoundId(emitter), fallbackId, null);
            List<String> events = SoundDeviceData.eventSounds(emitter);
            boolean loop = SoundDeviceData.isLoop(emitter);

            int curPower = Boolean.TRUE.equals(emitter.redstoneControlled) ? Compat1201.clamp(emitter.redstonePower, 0, 15) : 15;
            Integer prevPowerObj = LAST_POWER.put(emitter.id, curPower);
            if (!loop && Boolean.TRUE.equals(emitter.redstoneControlled)
                    && prevPowerObj != null && prevPowerObj <= 0 && curPower > 0 && sameDim && !masterMuted) {
                triggerOnce(emitter);
            }
            if (!sameDim || masterMuted || (mainId.isEmpty() && nightId.isEmpty() && alertId.isEmpty() && events.isEmpty())) {
                EmitterAcousticState stOff = STATES.get(emitter.id);
                if (stOff != null) stOff.lastFinalGain = 0.0f;
                continue;
            }

            Vec3 pos = worldPos(mc.level, emitter);
            float baseSpatialGain = computeWorldGain(mc, emitter, pos, false);
            if (baseSpatialGain <= 0.001f) {
                EmitterAcousticState stOff = STATES.get(emitter.id);
                if (stOff != null) stOff.lastFinalGain = 0.0f;
                continue;
            }

            EmitterAcousticState st = STATES.computeIfAbsent(emitter.id, k -> {
                EmitterAcousticState s = new EmitterAcousticState();
                s.smoothSchedule = SoundDeviceData.scheduleTarget(emitter.soundSchedule, dayTime, raining, thundering);
                s.smoothNight = SoundDeviceData.nightMixTarget(dayTime);
                s.nextEventTick = clientTickCounter + 40L + RNG.nextInt(80);
                return s;
            });
            st.lastUsingFallback = usedFallback;

            // 1. Day/Night/Dawn/Dusk/Weather smooth schedule crossfade + dual-track night blend
            float schedTarget = SoundDeviceData.scheduleTarget(emitter.soundSchedule, dayTime, raining, thundering);
            st.smoothSchedule += (schedTarget - st.smoothSchedule) * 0.05f;
            if (Math.abs(st.smoothSchedule - schedTarget) < 0.005f) st.smoothSchedule = schedTarget;

            float nightTarget = nightId.isEmpty() ? 0.0f : SoundDeviceData.nightMixTarget(dayTime);
            st.smoothNight += (nightTarget - st.smoothNight) * 0.04f;
            if (Math.abs(st.smoothNight - nightTarget) < 0.005f) st.smoothNight = nightTarget;

            // 2. Crowd density & agitation energy scaling (2 Hz shared actor cache)
            LOCAL_ACTOR_SCRATCH.clear();
            if (SoundDeviceData.crowdLinked(emitter)) {
                if (needCrowdSample && !actorsCollectedThisTick) {
                    CACHED_ACTORS.clear();
                    CrowdNavigation.collectActiveActors(mc.level, CACHED_ACTORS::add);
                    lastCrowdSampleTick = clientTickCounter;
                    actorsCollectedThisTick = true;
                }
                double r = SoundDeviceData.radius(emitter);
                double rSq = r * r;
                if (actorsCollectedThisTick) {
                    int near = 0;
                    int agitated = 0;
                    for (int ai = 0, an = CACHED_ACTORS.size(); ai < an; ai++) {
                        CrowdNavigation.ActiveActor act = CACHED_ACTORS.get(ai);
                        double dx = act.x() - pos.x, dz = act.z() - pos.z;
                        if (dx * dx + dz * dz <= rSq && Math.abs(act.y() - pos.y) <= 12.0) {
                            near++;
                            double spdSq = act.vx() * act.vx() + act.vz() * act.vz();
                            if (spdSq >= 7.5) agitated++;
                        }
                    }
                    st.lastNearbyActors = near;
                    st.lastAgitatedActors = agitated;
                    st.targetCrowd = SoundDeviceData.crowdEnergyFactor(near, agitated);
                }
                st.smoothCrowd += (st.targetCrowd - st.smoothCrowd) * 0.08f;
            } else {
                st.lastNearbyActors = 0;
                st.lastAgitatedActors = 0;
                st.smoothCrowd = 1.0f;
            }

            // 3. Throttled wall/door occlusion (Zone mode uses gentle listener indoor enclosure instead of single-lantern ray!)
            String spaceMode = SoundDeviceData.spaceMode(emitter);
            if (SoundDeviceData.occlusionEnabled(emitter)) {
                if (SoundDeviceData.SPACE_ZONE.equals(spaceMode)) {
                    // Inside a bound plaza/street, only gently muffle when player ducks inside a sealed room
                    st.targetOcclusion = listenerEnclosure >= 0.65f ? (listenerEnclosure - 0.55f) * 1.15f : 0.0f;
                } else if (clientTickCounter >= st.nextOccTick && occlusionRaysBudget > 0) {
                    st.targetOcclusion = sampleWallOcclusion(mc.level, listener, pos);
                    st.nextOccTick = clientTickCounter + 4L;
                    occlusionRaysBudget--;
                }
                st.smoothOcclusion += (st.targetOcclusion - st.smoothOcclusion) * 0.22f;
            } else {
                st.smoothOcclusion = 0.0f;
            }

            // 4. District Alert / Combat / Crowd Panic / Redstone-Tiered crossfade
            boolean hasAlertTrack = !alertId.isEmpty();
            if (hasAlertTrack) {
                String scope = JurisdictionZones.scopeKey(CrowdData.EMITTERS, emitter, pos.x, pos.z);
                boolean alertNow = WantedTracker.CLIENT.hasAnyWanted(scope, simTick);
                float crowdPanicMix = (st.lastNearbyActors >= 4 && st.lastAgitatedActors >= Math.max(3, st.lastNearbyActors / 2))
                        ? 0.55f : 0.0f;
                float redTierAlert = SoundDeviceData.redstoneTierAlertMix(emitter);
                float alertTarget = alertNow ? 1.0f : Math.max(crowdPanicMix, redTierAlert);
                st.smoothAlert += (alertTarget - st.smoothAlert) * 0.05f;
                if (Math.abs(st.smoothAlert - alertTarget) < 0.005f) st.smoothAlert = alertTarget;
            } else {
                st.smoothAlert = 0.0f;
            }

            float rainDuck = SoundDeviceData.rainOutdoorDuck(emitter.soundSchedule, raining, thundering, listenerEnclosure);
            float finalGain = Compat1201.clamp(baseSpatialGain * st.smoothSchedule * st.smoothCrowd * rainDuck, 0.0f, 1.0f);
            st.lastFinalGain = finalGain;
            if (finalGain <= 0.001f) continue;

            boolean spatial3d = SoundDeviceData.SPACE_POINT3D.equals(spaceMode);
            boolean directional = spatial3d && SoundDeviceData.directionalEnabled(emitter);
            boolean reverbOn = SoundDeviceData.reverbEnabled(emitter);
            if (reverbOn) anyReverbActive = true;
            float pitch = SoundDeviceData.effectivePitch(emitter);
            float[] dirVec = SoundDeviceData.mountDirectionVector(emitter.soundMount);
            String channel = SoundDeviceData.channel(emitter);

            // 5. Register main, night, and alert looping demands (same-channel emitters seamlessly merge with 3D centroid!)
            if (loop) {
                float peacefulGain = finalGain * (1.0f - st.smoothAlert);
                float dayGain = peacefulGain * (1.0f - st.smoothNight);
                float nightGain = peacefulGain * st.smoothNight;
                if (!mainId.isEmpty() && dayGain > 0.002f) {
                    String key = channel.isEmpty()
                            ? ("dev:" + emitter.id + "|main")
                            : ("ch:" + channel.toLowerCase(Locale.ROOT) + "|" + mainId + "|" + (spatial3d ? "3d" : "env"));
                    accumulateDemand(key, mainId, spatial3d, directional, reverbOn, dayGain, st.smoothOcclusion, pitch, pos, dirVec);
                }
                if (!nightId.isEmpty() && nightGain > 0.002f) {
                    String key = channel.isEmpty()
                            ? ("dev:" + emitter.id + "|night")
                            : ("ch:" + channel.toLowerCase(Locale.ROOT) + "|" + nightId + "|night|" + (spatial3d ? "3d" : "env"));
                    accumulateDemand(key, nightId, spatial3d, directional, reverbOn, nightGain, st.smoothOcclusion, pitch, pos, dirVec);
                }
                float alertGain = finalGain * st.smoothAlert;
                if (hasAlertTrack && alertGain > 0.002f) {
                    String key = channel.isEmpty()
                            ? ("dev:" + emitter.id + "|alert")
                            : ("ch:" + channel.toLowerCase(Locale.ROOT) + "|" + alertId + "|alert|" + (spatial3d ? "3d" : "env"));
                    accumulateDemand(key, alertId, spatial3d, directional, reverbOn, alertGain, st.smoothOcclusion, pitch, pos, dirVec);
                }
            }

            // 6. Gentle 1/tick mono pre-warm for audible event pools so the very first sprinkle never silently drops
            if (!paused && alReady && prewarmBudget > 0 && !events.isEmpty() && finalGain > 0.04f) {
                for (String evRaw : events) {
                    String evResolved = resolvePlayableSound(evRaw, fallbackId, null);
                    if (isOpenAlSound(evResolved)
                            && !MONO_BUFFER_CACHE.containsKey(evResolved)
                            && !FAILED_CUSTOM.contains(evResolved)
                            && !LOADING_KEYS.contains("m:" + evResolved)) {
                        loadCustomBuffer(evResolved, true);
                        prewarmBudget--;
                        break;
                    }
                }
            }

            // 7. Register into unified channel-level 3D sprinkle pool (so A1+A2+A3 share ONE balanced cadence across all nodes!)
            if (!paused && !events.isEmpty() && finalGain > 0.04f) {
                String poolKey = channel.isEmpty()
                        ? ("dev:" + emitter.id)
                        : ("ch:" + dim + "|" + channel.toLowerCase(Locale.ROOT));
                ChannelSprinklePool pool = CHANNEL_SPRINKLE_POOLS.computeIfAbsent(poolKey, k -> new ChannelSprinklePool());
                pool.emitters.add(emitter);
                pool.positions.add(pos);
                pool.gains.add(finalGain);
                pool.occlusions.add(st.smoothOcclusion);
                pool.pitches.add(pitch);
                if (reverbOn) pool.reverbEnabled = true;
                if (pool.events.isEmpty()) {
                    pool.events = events;
                    pool.intervalSec = SoundDeviceData.eventIntervalSeconds(emitter);
                    pool.fallbackId = fallbackId;
                    pool.layer = SoundDeviceData.sprinkleLayer(emitter);
                }
            }
        }

        // Dispatch channel-unified 3D event sprinkles (A1..An share one organic cadence & spawn around random audible peers/actors!)
        if (!paused && !CHANNEL_SPRINKLE_POOLS.isEmpty()) {
            for (var pEntry : CHANNEL_SPRINKLE_POOLS.entrySet()) {
                String poolKey = pEntry.getKey();
                ChannelSprinklePool pool = pEntry.getValue();
                long nextTick = CHANNEL_EVENT_NEXT_TICK.getOrDefault(poolKey, -1L);
                if (nextTick < 0L) {
                    CHANNEL_EVENT_NEXT_TICK.put(poolKey, clientTickCounter + 40L + RNG.nextInt(80));
                    continue;
                }
                if (clientTickCounter < nextTick) continue;
                long jitterTicks = Math.max(40L, Math.round(pool.intervalSec * (0.55 + RNG.nextDouble() * 0.90) * 20.0));
                CHANNEL_EVENT_NEXT_TICK.put(poolKey, clientTickCounter + jitterTicks);
                if (SPRINKLES.size() >= MAX_SPRINKLE_VOICES || pool.emitters.isEmpty() || pool.events.isEmpty()) continue;

                // Pick one audible node in this channel weighted by gain (natural multi-point surround!)
                float totalW = 0.0f;
                for (float g : pool.gains) totalW += g;
                int pickedIdx = 0;
                if (pool.emitters.size() > 1 && totalW > 1e-4f) {
                    float pick = RNG.nextFloat() * totalW;
                    float acc = 0.0f;
                    for (int i = 0; i < pool.gains.size(); i++) {
                        acc += pool.gains.get(i);
                        if (pick <= acc) { pickedIdx = i; break; }
                    }
                }
                CrowdData.Emitter chosenEm = pool.emitters.get(pickedIdx);
                Vec3 chosenPos = pool.positions.get(pickedIdx);
                float chosenGain = pool.gains.get(pickedIdx);
                float chosenOcc = pool.occlusions.get(pickedIdx);
                float chosenPitch = pool.pitches.get(pickedIdx);

                String rawChosen = pool.events.get(RNG.nextInt(pool.events.size()));
                String lastEv = CHANNEL_LAST_EVENT.getOrDefault(poolKey, "");
                if (pool.events.size() > 1 && rawChosen.equals(lastEv)) {
                    rawChosen = pool.events.get((pool.events.indexOf(rawChosen) + 1) % pool.events.size());
                }
                CHANNEL_LAST_EVENT.put(poolKey, rawChosen);
                String chosen = resolvePlayableSound(rawChosen, pool.fallbackId, null);
                if (chosen.isEmpty() || (isOpenAlSound(chosen) && !alReady)) continue;

                LOCAL_ACTOR_SCRATCH.clear();
                if (SoundDeviceData.crowdLinked(chosenEm) && !CACHED_ACTORS.isEmpty()) {
                    double r = SoundDeviceData.radius(chosenEm);
                    double rSq = r * r;
                    for (int ai = 0, an = CACHED_ACTORS.size(); ai < an; ai++) {
                        CrowdNavigation.ActiveActor act = CACHED_ACTORS.get(ai);
                        double dx = act.x() - chosenPos.x, dz = act.z() - chosenPos.z;
                        if (dx * dx + dz * dz <= rSq && Math.abs(act.y() - chosenPos.y) <= 12.0) {
                            LOCAL_ACTOR_SCRATCH.add(act);
                        }
                    }
                }
                String spMode = SoundDeviceData.spaceMode(chosenEm);
                CrowdData.Emitter boundZone = SoundDeviceData.SPACE_ZONE.equals(spMode) ? boundZoneFor(chosenEm) : null;
                Vec3 spPos = sampleSprinkleOrigin(chosenEm, boundZone, chosenPos, listener, LOCAL_ACTOR_SCRATCH, pool.layer);
                float spGain = Compat1201.clamp(chosenGain * (0.55f + RNG.nextFloat() * 0.35f), 0.04f, 1.0f);
                float spPitch = Compat1201.clamp(chosenPitch * (0.92f + RNG.nextFloat() * 0.16f), 0.5f, 2.0f);
                ActiveVoice spVoice = startVoice(mc, chosen, false, true, false, pool.reverbEnabled, false,
                        spPos.x, spPos.y, spPos.z, 0, 1, 0, spGain, chosenOcc, spPitch);
                if (spVoice != null) SPRINKLES.add(spVoice);
            }
        }
        CHANNEL_SPRINKLE_POOLS.clear();

        // Cap active looping voices to Top-K loudest merged demands so megacities never starve vanilla OpenAL sources
        if (DEMANDS.size() > MAX_ACTIVE_LOOP_VOICES) {
            pruneDemandsToTopK(MAX_ACTIVE_LOOP_VOICES);
        }

        // Update shared OpenAL EFX Reverb slot smoothly
        updateGlobalReverb(anyReverbActive || !SPRINKLES.isEmpty(), paused);

        // Reconcile active voices (soft fade-out for dropped loops + live distance/dim updates for once: voices!)
        for (Iterator<Map.Entry<String, ActiveVoice>> it = ACTIVE.entrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            String key = entry.getKey();
            ActiveVoice voice = entry.getValue();
            if (key.startsWith("once:")) {
                if (isFinished(voice) || (voice.dim != null && !voice.dim.equals(dim))) {
                    disposeHandle(voice);
                    it.remove();
                    continue;
                }
                CrowdData.Emitter owner = findSoundEmitterById(voice.ownerEmitterId);
                if (owner == null || !dim.equals(owner.dim) || masterMuted) {
                    voice.fadingOut = true;
                    voice.targetGain = 0.0f;
                } else if (!voice.fadingOut) {
                    Vec3 curPos = worldPos(mc.level, owner);
                    voice.targetGain = computeWorldGain(mc, owner, curPos, true);
                    voice.curX = curPos.x; voice.curY = curPos.y; voice.curZ = curPos.z;
                }
                if (owner != null && SoundDeviceData.occlusionEnabled(owner)) {
                    if ((clientTickCounter & 3L) == 0L) {
                        voice.lastOnceOcc = SoundDeviceData.SPACE_ZONE.equals(SoundDeviceData.spaceMode(owner))
                                ? (listenerEnclosure >= 0.65f ? (listenerEnclosure - 0.55f) * 1.15f : 0.0f)
                                : sampleWallOcclusion(mc.level, listener, new Vec3(voice.curX, voice.curY, voice.curZ));
                    }
                } else {
                    voice.lastOnceOcc = 0.0f;
                }
                float occ = voice.lastOnceOcc;
                if (voice.fadingOut) {
                    voice.currentGain = Math.max(0.0f, voice.currentGain - 0.10f);
                    if (voice.currentGain <= 0.002f) {
                        disposeHandle(voice);
                        it.remove();
                        continue;
                    }
                } else {
                    voice.currentGain += (voice.targetGain - voice.currentGain) * 0.25f;
                }
                applyLiveState(mc, voice, voice.currentGain, occ, voice.basePitch,
                        voice.curX, voice.curY, voice.curZ, voice.dirX, voice.dirY, voice.dirZ,
                        voice.spatial3d, voice.directional, voice.reverbEnabled, paused);
                continue;
            }

            MergedVoiceDemand demand = DEMANDS.get(key);
            boolean mismatch = demand == null || !demand.soundId.equals(voice.soundId) || demand.spatial3d != voice.spatial3d;
            if (isFinished(voice)) {
                disposeHandle(voice);
                it.remove();
            } else if (mismatch) {
                // Soft fade-out eliminates audio pop/click when leaving radius or toggling redstone
                voice.fadingOut = true;
                voice.currentGain = Math.max(0.0f, voice.currentGain - 0.10f);
                if (voice.currentGain <= 0.002f) {
                    disposeHandle(voice);
                    it.remove();
                } else {
                    // Preserve last occlusion during fade-out so muffled voices never spike louder before disappearing!
                    applyLiveState(mc, voice, voice.currentGain, voice.lastOcclusion, voice.basePitch,
                            voice.curX, voice.curY, voice.curZ, voice.dirX, voice.dirY, voice.dirZ,
                            voice.spatial3d, voice.directional, voice.reverbEnabled, paused);
                }
            } else {
                voice.fadingOut = false;
                voice.targetGain = demand.maxGain;
                // Smooth fade-in and dynamic gain tracking
                float delta = voice.targetGain - voice.currentGain;
                float step = delta > 0 ? Math.min(delta, Math.max(0.06f, delta * 0.28f))
                        : Math.max(delta, Math.min(-0.06f, delta * 0.28f));
                voice.currentGain = Compat1201.clamp(voice.currentGain + step, 0.0f, 1.0f);

                double invW = demand.weightSum > 1e-6 ? (1.0 / demand.weightSum) : 1.0;
                double tx = demand.weightedX * invW;
                double ty = demand.weightedY * invW;
                double tz = demand.weightedZ * invW;
                // Smooth 3D centroid panning across multi-speaker channels (zero teleport!)
                voice.curX += (tx - voice.curX) * 0.25;
                voice.curY += (ty - voice.curY) * 0.25;
                voice.curZ += (tz - voice.curZ) * 0.25;
                float dLen = (float) Math.sqrt(demand.weightedDirX * demand.weightedDirX
                        + demand.weightedDirY * demand.weightedDirY
                        + demand.weightedDirZ * demand.weightedDirZ);
                if (dLen > 1e-4f) {
                    voice.dirX = (float) (demand.weightedDirX / dLen);
                    voice.dirY = (float) (demand.weightedDirY / dLen);
                    voice.dirZ = (float) (demand.weightedDirZ / dLen);
                }
                voice.basePitch = (float) Compat1201.clamp(demand.weightedPitch * invW, SoundDeviceData.MIN_PITCH, SoundDeviceData.MAX_PITCH);
                voice.directional = demand.directional;
                voice.reverbEnabled = demand.reverbEnabled;
                voice.lastOcclusion = demand.minOcclusion;
                applyLiveState(mc, voice, voice.currentGain, demand.minOcclusion, voice.basePitch,
                        voice.curX, voice.curY, voice.curZ, voice.dirX, voice.dirY, voice.dirZ,
                        voice.spatial3d, voice.directional, voice.reverbEnabled, paused);
            }
        }

        // Start newly demanded voices
        if (!paused) {
            for (var entry : DEMANDS.entrySet()) {
                String key = entry.getKey();
                if (ACTIVE.containsKey(key)) continue;
                MergedVoiceDemand d = entry.getValue();
                if (isOpenAlSound(d.soundId) && !alReady) continue;
                double invW = d.weightSum > 1e-6 ? (1.0 / d.weightSum) : 1.0;
                double sx = d.weightedX * invW;
                double sy = d.weightedY * invW;
                double sz = d.weightedZ * invW;
                float dLen = (float) Math.sqrt(d.weightedDirX * d.weightedDirX
                        + d.weightedDirY * d.weightedDirY + d.weightedDirZ * d.weightedDirZ);
                float dx = dLen > 1e-4f ? (float) (d.weightedDirX / dLen) : 0.0f;
                float dy = dLen > 1e-4f ? (float) (d.weightedDirY / dLen) : 1.0f;
                float dz = dLen > 1e-4f ? (float) (d.weightedDirZ / dLen) : 0.0f;
                float pitch = (float) Compat1201.clamp(d.weightedPitch * invW, SoundDeviceData.MIN_PITCH, SoundDeviceData.MAX_PITCH);
                ActiveVoice started = startVoice(mc, d.soundId, true, d.spatial3d, d.directional, d.reverbEnabled, false,
                        sx, sy, sz, dx, dy, dz, d.maxGain, d.minOcclusion, pitch);
                if (started != null) {
                    ACTIVE.put(key, started);
                }
            }
        }

        STATES.keySet().retainAll(PRESENT_IDS);
        LAST_POWER.keySet().retainAll(PRESENT_IDS);
        PRESENT_IDS.clear();
        DEMANDS.clear();
    }

    /** Keeps only the K loudest audible demands (effective occluded gain) so OpenAL source pools stay healthy. */
    private static void pruneDemandsToTopK(int k) {
        if (DEMANDS.size() <= k) return;
        List<Map.Entry<String, MergedVoiceDemand>> entries = new ArrayList<>(DEMANDS.entrySet());
        entries.sort((a, b) -> {
            float ga = a.getValue().maxGain * (1.0f - a.getValue().minOcclusion * 0.55f);
            float gb = b.getValue().maxGain * (1.0f - b.getValue().minOcclusion * 0.55f);
            return Float.compare(gb, ga);
        });
        for (int i = k; i < entries.size(); i++) {
            DEMANDS.remove(entries.get(i).getKey());
        }
    }

    private static CrowdData.Emitter findSoundEmitterById(String id) {
        if (id == null) return null;
        for (CrowdData.Emitter e : CrowdData.EMITTERS) {
            if (SoundDeviceData.isSoundDevice(e) && id.equals(e.id)) return e;
        }
        return null;
    }

    private static void accumulateDemand(String key, String soundId, boolean spatial3d, boolean directional,
                                         boolean reverbEnabled, float gain, float occlusion, float pitch,
                                         Vec3 pos, float[] dirVec) {
        MergedVoiceDemand d = DEMANDS.get(key);
        if (d == null) {
            d = new MergedVoiceDemand();
            d.soundId = soundId;
            d.spatial3d = spatial3d;
            d.directional = directional;
            d.reverbEnabled = reverbEnabled;
            d.maxGain = gain;
            d.minOcclusion = occlusion;
            d.weightSum = gain;
            d.weightedX = pos.x * gain;
            d.weightedY = pos.y * gain;
            d.weightedZ = pos.z * gain;
            d.weightedDirX = dirVec[0] * gain;
            d.weightedDirY = dirVec[1] * gain;
            d.weightedDirZ = dirVec[2] * gain;
            d.weightedPitch = pitch * gain;
            DEMANDS.put(key, d);
        } else {
            if (gain > d.maxGain) d.maxGain = gain;
            if (occlusion < d.minOcclusion) d.minOcclusion = occlusion;
            if (reverbEnabled) d.reverbEnabled = true;
            if (directional) d.directional = true;
            d.weightSum += gain;
            d.weightedX += pos.x * gain;
            d.weightedY += pos.y * gain;
            d.weightedZ += pos.z * gain;
            d.weightedDirX += dirVec[0] * gain;
            d.weightedDirY += dirVec[1] * gain;
            d.weightedDirZ += dirVec[2] * gain;
            d.weightedPitch += pitch * gain;
        }
    }

    private static void updatePreview(Minecraft mc, boolean paused) {
        if (previewHandle == null) return;
        if (isFinished(previewHandle)) {
            stopPreview();
            return;
        }
        if (previewHandle.custom && previewHandle.alSource != 0 && isSameLiveAlContext()) {
            float gain = scaledMasterAmbient(mc, previewHandle.previewVolume);
            AL10.alSourcef(previewHandle.alSource, AL10.AL_GAIN, gain);
        }
    }

    private static float scaledMasterAmbient(Minecraft mc, float gain) {
        float master = mc.options.getSoundSourceVolume(SoundSource.MASTER);
        float ambient = mc.options.getSoundSourceVolume(SoundSource.AMBIENT);
        return Compat1201.clamp(gain * master * ambient, 0.0f, 1.0f);
    }

    private static ActiveVoice startVoice(Minecraft mc, String soundId, boolean loop, boolean spatial3d,
                                          boolean directional, boolean reverbEnabled, boolean isPreview,
                                          double x, double y, double z, float dirX, float dirY, float dirZ,
                                          float targetGain, float occlusion, float pitch) {
        // Soft fade-in for world loops; immediate attack for previews & one-shot signals
        float startGain = (loop && !isPreview) ? Math.min(targetGain, 0.02f) : targetGain;
        float occludedGain = startGain * (1.0f - occlusion * 0.55f);
        float clampedPitch = Compat1201.clamp(pitch, 0.5f, 2.0f);
        if (isOpenAlSound(soundId)) {
            if (!ensureAlContext()) return null;
            int buffer = loadCustomBuffer(soundId, spatial3d);
            if (buffer == 0) return null;
            int source = AL10.alGenSources();
            if (source == 0) return null;
            AL10.alSourcei(source, AL10.AL_BUFFER, buffer);
            AL10.alSourcei(source, AL10.AL_LOOPING, loop ? AL10.AL_TRUE : AL10.AL_FALSE);
            if (spatial3d) {
                AL10.alSourcei(source, AL10.AL_SOURCE_RELATIVE, AL10.AL_FALSE);
                AL10.alSource3f(source, AL10.AL_POSITION, (float) x, (float) y, (float) z);
                applyCone(source, directional, dirX, dirY, dirZ);
            } else {
                AL10.alSourcei(source, AL10.AL_SOURCE_RELATIVE, AL10.AL_TRUE);
                AL10.alSource3f(source, AL10.AL_POSITION, 0.0f, 0.0f, 0.0f);
                applyCone(source, false, 0, 1, 0);
            }
            AL10.alSourcef(source, AL10.AL_ROLLOFF_FACTOR, 0.0f);
            AL10.alSourcef(source, AL10.AL_PITCH, clampedPitch);
            AL10.alSourcef(source, AL10.AL_GAIN, scaledMasterAmbient(mc, occludedGain));

            // Random start phase on looping tracks so multiple similar devices never phase-lock!
            if (loop && !isPreview) {
                try {
                    int bytes = AL10.alGetBufferi(buffer, AL10.AL_SIZE);
                    int freq = AL10.alGetBufferi(buffer, AL10.AL_FREQUENCY);
                    int ch = AL10.alGetBufferi(buffer, AL10.AL_CHANNELS);
                    int bits = AL10.alGetBufferi(buffer, AL10.AL_BITS);
                    int bps = freq * Math.max(1, ch) * Math.max(1, bits / 8);
                    if (bytes > 0 && bps > 0) {
                        float dur = bytes / (float) bps;
                        if (dur > 1.2f) {
                            AL11.alSourcef(source, AL11.AL_SEC_OFFSET, RNG.nextFloat() * dur * 0.90f);
                        }
                    }
                } catch (Throwable ignored) {}
            }

            int filter = 0;
            float initHf = Compat1201.clamp(1.0f - occlusion * 0.84f, 0.16f, 1.0f);
            if (efxAvailable) {
                try {
                    filter = EXTEfx.alGenFilters();
                    if (filter != 0) {
                        EXTEfx.alFilteri(filter, EXTEfx.AL_FILTER_TYPE, EXTEfx.AL_FILTER_LOWPASS);
                        EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAIN, 1.0f);
                        EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAINHF, initHf);
                        AL10.alSourcei(source, EXTEfx.AL_DIRECT_FILTER, filter);
                    }
                } catch (Throwable ignored) {
                    filter = 0;
                }
            }
            boolean reverbAttached = false;
            if (reverbEnabled && !isPreview && efxReverbAvailable && reverbSlot != 0) {
                try {
                    AL10.alGetError();
                    AL11.alSource3i(source, EXTEfx.AL_AUXILIARY_SEND_FILTER, reverbSlot, 0, EXTEfx.AL_FILTER_NULL);
                    if (AL10.alGetError() == AL10.AL_NO_ERROR) {
                        reverbAttached = true;
                    } else {
                        efxReverbAvailable = false;
                    }
                } catch (Throwable ignored) {
                    efxReverbAvailable = false;
                }
            }
            AL10.alSourcePlay(source);
            ActiveVoice handle = new ActiveVoice();
            handle.soundId = soundId;
            handle.loop = loop;
            handle.custom = true;
            handle.spatial3d = spatial3d;
            handle.directional = directional;
            handle.reverbEnabled = reverbEnabled;
            handle.reverbAttached = reverbAttached;
            handle.alSource = source;
            handle.alFilter = filter;
            handle.currentGain = startGain;
            handle.targetGain = targetGain;
            handle.previewVolume = targetGain;
            handle.basePitch = clampedPitch;
            handle.lastPitch = clampedPitch;
            handle.lastFilterHf = initHf;
            handle.lastOcclusion = occlusion;
            handle.curX = x; handle.curY = y; handle.curZ = z;
            handle.dirX = dirX; handle.dirY = dirY; handle.dirZ = dirZ;
            return handle;
        }
        ResourceLocation loc = ResourceLocation.tryParse(soundId);
        if (loc == null) return null;
        SoundEvent soundEvent = BuiltInRegistries.SOUND_EVENT.get(loc);
        if (soundEvent == null) return null;
        FieldVanillaSound instance = new FieldVanillaSound(soundEvent, loop, spatial3d, x, y, z, occludedGain, clampedPitch);
        mc.getSoundManager().play(instance);
        ActiveVoice handle = new ActiveVoice();
        handle.soundId = soundId;
        handle.loop = loop;
        handle.custom = false;
        handle.spatial3d = spatial3d;
        handle.directional = directional;
        handle.reverbEnabled = reverbEnabled;
        handle.vanillaInstance = instance;
        handle.currentGain = startGain;
        handle.targetGain = targetGain;
        handle.previewVolume = targetGain;
        handle.basePitch = clampedPitch;
        handle.curX = x; handle.curY = y; handle.curZ = z;
        return handle;
    }

    private static void applyCone(int source, boolean directional, float dx, float dy, float dz) {
        if (directional) {
            AL10.alSource3f(source, AL10.AL_DIRECTION, dx, dy, dz);
            AL10.alSourcef(source, AL10.AL_CONE_INNER_ANGLE, 85.0f);
            AL10.alSourcef(source, AL10.AL_CONE_OUTER_ANGLE, 175.0f);
            AL10.alSourcef(source, AL10.AL_CONE_OUTER_GAIN, 0.42f);
        } else {
            AL10.alSourcef(source, AL10.AL_CONE_INNER_ANGLE, 360.0f);
            AL10.alSourcef(source, AL10.AL_CONE_OUTER_ANGLE, 360.0f);
            AL10.alSourcef(source, AL10.AL_CONE_OUTER_GAIN, 1.0f);
        }
    }

    private static void applyLiveState(Minecraft mc, ActiveVoice active, float gain, float occlusion, float pitch,
                                       double x, double y, double z, float dirX, float dirY, float dirZ,
                                       boolean spatial3d, boolean directional, boolean reverbEnabled, boolean paused) {
        float occludedGain = gain * (1.0f - occlusion * 0.55f);
        if (active.custom && active.alSource != 0) {
            if (!isSameLiveAlContext()) return;
            if (paused && !active.paused) {
                AL10.alSourcePause(active.alSource);
                active.paused = true;
            } else if (!paused && active.paused) {
                AL10.alSourcePlay(active.alSource);
                active.paused = false;
            }
            if (!paused) {
                AL10.alSourcef(active.alSource, AL10.AL_GAIN, scaledMasterAmbient(mc, occludedGain));
                float clampedPitch = Compat1201.clamp(pitch, 0.5f, 2.0f);
                if (Math.abs(clampedPitch - active.lastPitch) > 0.005f) {
                    AL10.alSourcef(active.alSource, AL10.AL_PITCH, clampedPitch);
                    active.lastPitch = clampedPitch;
                }
                if (spatial3d) {
                    AL10.alSource3f(active.alSource, AL10.AL_POSITION, (float) x, (float) y, (float) z);
                    applyCone(active.alSource, directional, dirX, dirY, dirZ);
                }
                if (efxAvailable && active.alFilter != 0) {
                    float gainHf = Compat1201.clamp(1.0f - occlusion * 0.84f, 0.16f, 1.0f);
                    if (Math.abs(gainHf - active.lastFilterHf) > 0.01f) {
                        try {
                            EXTEfx.alFilterf(active.alFilter, EXTEfx.AL_LOWPASS_GAINHF, gainHf);
                            AL10.alSourcei(active.alSource, EXTEfx.AL_DIRECT_FILTER, active.alFilter);
                            active.lastFilterHf = gainHf;
                        } catch (Throwable ignored) {}
                    }
                }
                if (efxReverbAvailable && reverbSlot != 0) {
                    boolean wantReverb = reverbEnabled;
                    if (wantReverb && !active.reverbAttached) {
                        try {
                            AL11.alSource3i(active.alSource, EXTEfx.AL_AUXILIARY_SEND_FILTER, reverbSlot, 0, EXTEfx.AL_FILTER_NULL);
                            active.reverbAttached = true;
                        } catch (Throwable ignored) {}
                    } else if (!wantReverb && active.reverbAttached) {
                        try {
                            AL11.alSource3i(active.alSource, EXTEfx.AL_AUXILIARY_SEND_FILTER, EXTEfx.AL_EFFECTSLOT_NULL, 0, EXTEfx.AL_FILTER_NULL);
                            active.reverbAttached = false;
                        } catch (Throwable ignored) {}
                    }
                }
            }
        } else if (active.vanillaInstance != null) {
            active.vanillaInstance.setLiveVolume(occludedGain);
            active.vanillaInstance.setLivePitch(pitch);
            if (spatial3d) active.vanillaInstance.setPos(x, y, z);
        }
    }

    private static boolean isFinished(ActiveVoice active) {
        if (active.custom) {
            if (active.alSource == 0 || !isSameLiveAlContext()) return true;
            int state = AL10.alGetSourcei(active.alSource, AL10.AL_SOURCE_STATE);
            return state != AL10.AL_PLAYING && state != AL10.AL_PAUSED;
        }
        return active.vanillaInstance == null || active.vanillaInstance.isStopped()
                || !Minecraft.getInstance().getSoundManager().isActive(active.vanillaInstance);
    }

    private static void fadeOutVoice(String key) {
        ActiveVoice active = ACTIVE.get(key);
        if (active != null) {
            active.fadingOut = true;
            active.targetGain = 0.0f;
        }
    }

    private static void stopVoice(String key) {
        ActiveVoice active = ACTIVE.remove(key);
        if (active != null) disposeHandle(active);
    }

    private static void disposeHandle(ActiveVoice active) {
        if (active.custom) {
            if (isSameLiveAlContext()) {
                if (active.alSource != 0) {
                    try {
                        AL10.alSourceStop(active.alSource);
                        if (active.reverbAttached) {
                            AL11.alSource3i(active.alSource, EXTEfx.AL_AUXILIARY_SEND_FILTER, EXTEfx.AL_EFFECTSLOT_NULL, 0, EXTEfx.AL_FILTER_NULL);
                        }
                        if (efxAvailable && active.alFilter != 0) {
                            AL10.alSourcei(active.alSource, EXTEfx.AL_DIRECT_FILTER, EXTEfx.AL_FILTER_NULL);
                        }
                        AL10.alSourcei(active.alSource, AL10.AL_BUFFER, 0);
                        AL10.alDeleteSources(active.alSource);
                    } catch (Throwable ignored) {}
                }
                if (efxAvailable && active.alFilter != 0) {
                    try { EXTEfx.alDeleteFilters(active.alFilter); } catch (Throwable ignored) {}
                }
            }
            active.alSource = 0;
            active.alFilter = 0;
            active.reverbAttached = false;
        } else if (active.vanillaInstance != null) {
            active.vanillaInstance.stopNow();
            try { Minecraft.getInstance().getSoundManager().stop(active.vanillaInstance); } catch (Throwable ignored) {}
            active.vanillaInstance = null;
        }
    }

    public static void clear() {
        SoundDeviceClient.clearSession();
        boolean sameAl = isSameLiveAlContext();
        stopPreview();
        for (ActiveVoice active : new ArrayList<>(ACTIVE.values())) disposeHandle(active);
        ACTIVE.clear();
        for (ActiveVoice sp : new ArrayList<>(SPRINKLES)) disposeHandle(sp);
        SPRINKLES.clear();
        STATES.clear();
        CHANNEL_EVENT_NEXT_TICK.clear();
        CHANNEL_LAST_EVENT.clear();
        CHANNEL_SPRINKLE_POOLS.clear();
        LAST_POWER.clear();
        BOUND_ZONES.clear();
        boundZoneRevision = Long.MIN_VALUE;
        lastCrowdSampleTick = -1000L;
        lastRoomProbeTick = -1000L;
        if (sameAl) {
            for (Integer buf : STEREO_BUFFER_CACHE.values()) {
                if (buf != null && buf != 0) try { AL10.alDeleteBuffers(buf); } catch (Throwable ignored) {}
            }
            for (Integer buf : MONO_BUFFER_CACHE.values()) {
                if (buf != null && buf != 0 && !STEREO_BUFFER_CACHE.containsValue(buf)) {
                    try { AL10.alDeleteBuffers(buf); } catch (Throwable ignored) {}
                }
            }
            if (reverbSlot != 0) {
                try {
                    EXTEfx.alAuxiliaryEffectSloti(reverbSlot, EXTEfx.AL_EFFECTSLOT_EFFECT, EXTEfx.AL_EFFECT_NULL);
                    EXTEfx.alDeleteAuxiliaryEffectSlots(reverbSlot);
                } catch (Throwable ignored) {}
            }
            if (reverbEffect != 0) {
                try { EXTEfx.alDeleteEffects(reverbEffect); } catch (Throwable ignored) {}
            }
        }
        reverbSlot = 0;
        reverbEffect = 0;
        efxProbed = false;
        efxReverbAvailable = false;
        lastAppliedReverbGain = -1.0f;
        lastAppliedReverbDecay = -1.0f;
        lastAppliedReverbHf = -1.0f;
        STEREO_BUFFER_CACHE.clear();
        MONO_BUFFER_CACHE.clear();
        STEREO_BUFFER_BYTES.clear();
        MONO_BUFFER_BYTES.clear();
        NATIVE_MONO_IDS.clear();
        totalCachedPcmBytes = 0L;
        FAILED_CUSTOM.clear();
        budgetRetryAt.clear();
        EXISTING_CUSTOM_FILES.clear();
        MISSING_CUSTOM_FILES.clear();
        LOADING_KEYS.clear();
        READY_DECODES.clear();
        pendingPreviewSoundId = null;
        pendingOnceEmitterId = null;
        pendingOnceSoundId = null;
        decodeEpoch++;
    }

    private static void drainDecodedBuffers(Minecraft mc) {
        int budget = 4;
        while (budget-- > 0) {
            DecodedPcm done = READY_DECODES.poll();
            if (done == null) break;
            String loadKey = (done.monoOnly() ? "m:" : "s:") + done.soundId();
            if (done.epoch() != decodeEpoch) continue;
            LOADING_KEYS.remove(loadKey);
            if (done.failed() || done.pcm() == null || done.pcm().length == 0) {
                FAILED_CUSTOM.add(done.soundId());
                if (done.soundId().equals(pendingPreviewSoundId)) pendingPreviewSoundId = null;
                continue;
            }
            long pcmLen = done.pcm().length;
            if (!(done.monoOnly() ? MONO_BUFFER_CACHE : STEREO_BUFFER_CACHE).containsKey(done.soundId())) {
                evictForBudget(pcmLen);
                // All remaining buffers may be playing. Avoid exceeding the cap or re-decoding every tick.
                if (totalCachedPcmBytes + pcmLen > MAX_TOTAL_PCM_BYTES || bufferCount() >= MAX_CACHED_BUFFERS) {
                    budgetRetryAt.put(loadKey, net.minecraft.Util.getMillis() + 2000L);
                    if (done.soundId().equals(pendingPreviewSoundId)) pendingPreviewSoundId = null;
                    if (done.soundId().equals(pendingOnceSoundId)) {
                        pendingOnceSoundId = null;
                        pendingOnceEmitterId = null;
                    }
                    continue;
                }
            }
            if (done.monoOnly()) {
                if (!MONO_BUFFER_CACHE.containsKey(done.soundId())) {
                    int mBuf = uploadPcmToAlBuffer(done.pcm(), AL10.AL_FORMAT_MONO16, done.sampleRate());
                    if (mBuf != 0) {
                        MONO_BUFFER_CACHE.put(done.soundId(), mBuf);
                        MONO_BUFFER_BYTES.put(done.soundId(), pcmLen);
                        totalCachedPcmBytes += pcmLen;
                    }
                }
            } else {
                if (!STEREO_BUFFER_CACHE.containsKey(done.soundId())) {
                    int sBuf = uploadPcmToAlBuffer(done.pcm(), done.alFormat(), done.sampleRate());
                    if (sBuf == 0) {
                        FAILED_CUSTOM.add(done.soundId());
                        if (done.soundId().equals(pendingPreviewSoundId)) pendingPreviewSoundId = null;
                        continue;
                    }
                    STEREO_BUFFER_CACHE.put(done.soundId(), sBuf);
                    STEREO_BUFFER_BYTES.put(done.soundId(), pcmLen);
                    totalCachedPcmBytes += pcmLen;
                    if (done.alFormat() == AL10.AL_FORMAT_MONO16) {
                        // A 3D request may have completed first. Never overwrite its live OpenAL buffer.
                        if (MONO_BUFFER_CACHE.putIfAbsent(done.soundId(), sBuf) == null) {
                            NATIVE_MONO_IDS.add(done.soundId());
                        }
                    }
                }
                if (done.soundId().equals(pendingPreviewSoundId)) {
                    String pid = pendingPreviewSoundId;
                    float pvol = pendingPreviewVolume;
                    float ppitch = pendingPreviewPitch;
                    boolean ploop = pendingPreviewLoop;
                    pendingPreviewSoundId = null;
                    ActiveVoice handle = startVoice(mc, pid, ploop, false, false, false, true,
                            0, 0, 0, 0, 1, 0, pvol, 0.0f, ppitch);
                    if (handle != null) {
                        handle.previewVolume = pvol;
                        previewHandle = handle;
                    }
                }
            }
            if (done.soundId().equals(pendingOnceSoundId) && pendingOnceEmitterId != null) {
                CrowdData.Emitter pendingEmitter = findSoundEmitterById(pendingOnceEmitterId);
                pendingOnceEmitterId = null;
                pendingOnceSoundId = null;
                if (pendingEmitter != null) {
                    triggerOnce(pendingEmitter);
                }
            }
        }
    }

    private static int bufferCount() {
        return STEREO_BUFFER_CACHE.size() + MONO_BUFFER_CACHE.size() - NATIVE_MONO_IDS.size();
    }

    /** LRU eviction respecting both entry cap (48) and total OpenAL PCM memory budget (128 MB). */
    private static void evictForBudget(long incomingBytes) {
        if (bufferCount() < MAX_CACHED_BUFFERS
                && totalCachedPcmBytes + incomingBytes <= MAX_TOTAL_PCM_BYTES) {
            return;
        }
        Set<String> inUse = new HashSet<>();
        for (ActiveVoice a : ACTIVE.values()) if (a.custom) inUse.add(a.soundId);
        for (ActiveVoice a : SPRINKLES) if (a.custom) inUse.add(a.soundId);
        if (previewHandle != null && previewHandle.custom) inUse.add(previewHandle.soundId);

        // First evict unused mono-only downmixes
        for (var it = MONO_BUFFER_CACHE.entrySet().iterator(); it.hasNext(); ) {
            if (bufferCount() < MAX_CACHED_BUFFERS
                    && totalCachedPcmBytes + incomingBytes <= MAX_TOTAL_PCM_BYTES) return;
            var e = it.next();
            String id = e.getKey();
            if (inUse.contains(id) || NATIVE_MONO_IDS.contains(id)) continue;
            if (isSameLiveAlContext()) {
                try { AL10.alDeleteBuffers(e.getValue()); } catch (Throwable ignored) {}
            }
            Long b = MONO_BUFFER_BYTES.remove(id);
            if (b != null) totalCachedPcmBytes = Math.max(0L, totalCachedPcmBytes - b);
            it.remove();
        }
        // Then evict unused stereo (and paired native mono) entries in LRU order
        for (var it = STEREO_BUFFER_CACHE.entrySet().iterator(); it.hasNext(); ) {
            if (bufferCount() < MAX_CACHED_BUFFERS
                    && totalCachedPcmBytes + incomingBytes <= MAX_TOTAL_PCM_BYTES) return;
            var e = it.next();
            String id = e.getKey();
            if (inUse.contains(id)) continue;
            Integer mBuf = MONO_BUFFER_CACHE.remove(id);
            NATIVE_MONO_IDS.remove(id);
            if (isSameLiveAlContext()) {
                try { AL10.alDeleteBuffers(e.getValue()); } catch (Throwable ignored) {}
                if (mBuf != null && !mBuf.equals(e.getValue())) {
                    try { AL10.alDeleteBuffers(mBuf); } catch (Throwable ignored) {}
                }
            }
            Long sb = STEREO_BUFFER_BYTES.remove(id);
            Long mb = MONO_BUFFER_BYTES.remove(id);
            if (sb != null) totalCachedPcmBytes = Math.max(0L, totalCachedPcmBytes - sb);
            if (mb != null) totalCachedPcmBytes = Math.max(0L, totalCachedPcmBytes - mb);
            it.remove();
        }
    }

    private static int uploadPcmToAlBuffer(byte[] pcmBytes, int format, int sampleRate) {
        if (!isSameLiveAlContext() || pcmBytes == null || pcmBytes.length == 0 || sampleRate <= 0) return 0;
        ByteBuffer nativeBuf = MemoryUtil.memAlloc(pcmBytes.length);
        try {
            nativeBuf.put(pcmBytes).flip();
            AL10.alGetError();
            int buffer = AL10.alGenBuffers();
            if (buffer == 0) return 0;
            AL10.alBufferData(buffer, format, nativeBuf, sampleRate);
            if (AL10.alGetError() != AL10.AL_NO_ERROR) {
                AL10.alDeleteBuffers(buffer);
                return 0;
            }
            return buffer;
        } finally {
            MemoryUtil.memFree(nativeBuf);
        }
    }

    /** On-demand stereo or mono OpenAL buffer loader (avoids uploading unused mono copies for stereo ambient tracks!). */
    private static int loadCustomBuffer(String soundId, boolean monoFor3d) {
        if (!ensureAlContext()) return 0;
        if (monoFor3d) {
            Integer existingMono = MONO_BUFFER_CACHE.get(soundId);
            if (existingMono != null) return existingMono;
        } else {
            Integer existingStereo = STEREO_BUFFER_CACHE.get(soundId);
            if (existingStereo != null) return existingStereo;
        }
        if (FAILED_CUSTOM.contains(soundId)) return 0;
        String loadKey = (monoFor3d ? "m:" : "s:") + soundId;
        Long retry = budgetRetryAt.get(loadKey);
        if (retry != null) {
            if (net.minecraft.Util.getMillis() < retry) return 0;
            budgetRetryAt.remove(loadKey);
        }
        if (!LOADING_KEYS.add(loadKey)) return 0;

        if (isBuiltin(soundId)) {
            String rel = soundId.substring(BUILTIN_PREFIX.length());
            if (!isSafeRelativeSoundPath(rel) || SoundDevicePlayer.class.getResource(BUILTIN_PACK_ROOT + rel) == null) {
                LOADING_KEYS.remove(loadKey);
                FAILED_CUSTOM.add(soundId);
                return 0;
            }
            long epoch = decodeEpoch;
            String lower = rel.toLowerCase(Locale.ROOT);
            DECODE_EXECUTOR.execute(() -> {
                if (epoch != decodeEpoch) return;
                DecodedPcm decoded = null;
                try (InputStream in = SoundDevicePlayer.class.getResourceAsStream(BUILTIN_PACK_ROOT + rel)) {
                    if (in != null) {
                        byte[] bytes = in.readNBytes((int) MAX_AUDIO_FILE_BYTES + 1);
                        if (bytes.length > 0 && bytes.length <= MAX_AUDIO_FILE_BYTES) {
                            if (lower.endsWith(".ogg")) decoded = decodeOggOffThread(soundId, epoch, monoFor3d, bytes);
                            else if (lower.endsWith(".wav")) decoded = decodeWavBytesOffThread(soundId, epoch, monoFor3d, bytes);
                        }
                    }
                } catch (Throwable error) {
                    Bustling.LOGGER.warn("[Bustling] 无法异步解码内置音效 {}: {}", rel, error.toString());
                }
                READY_DECODES.add(decoded != null ? decoded : new DecodedPcm(soundId, epoch, monoFor3d, null, 0, 0, true));
            });
            return 0;
        }

        String rel = soundId.substring(CUSTOM_PREFIX.length());
        Path root = soundsDir().toAbsolutePath().normalize();
        Path file = root.resolve(rel).normalize();
        if (!file.startsWith(root) || !Files.isRegularFile(file)) {
            LOADING_KEYS.remove(loadKey);
            FAILED_CUSTOM.add(soundId);
            return 0;
        }
        try {
            long size = Files.size(file);
            if (size <= 0L || size > MAX_AUDIO_FILE_BYTES) {
                LOADING_KEYS.remove(loadKey);
                FAILED_CUSTOM.add(soundId);
                return 0;
            }
        } catch (IOException e) {
            LOADING_KEYS.remove(loadKey);
            FAILED_CUSTOM.add(soundId);
            return 0;
        }
        long epoch = decodeEpoch;
        String lower = rel.toLowerCase(Locale.ROOT);
        DECODE_EXECUTOR.execute(() -> {
            if (epoch != decodeEpoch) return;
            DecodedPcm decoded = null;
            try (InputStream in = Files.newInputStream(file)) {
                byte[] bytes = in.readNBytes((int) MAX_AUDIO_FILE_BYTES + 1);
                if (bytes.length > MAX_AUDIO_FILE_BYTES) throw new IOException("audio file size limit");
                if (lower.endsWith(".ogg")) decoded = decodeOggOffThread(soundId, epoch, monoFor3d, bytes);
                else if (lower.endsWith(".wav")) decoded = decodeWavBytesOffThread(soundId, epoch, monoFor3d, bytes);
            } catch (Throwable error) {
                Bustling.LOGGER.warn("[Bustling] 无法异步解码自定义音频 {}: {}", rel, error.toString());
            }
            READY_DECODES.add(decoded != null ? decoded : new DecodedPcm(soundId, epoch, monoFor3d, null, 0, 0, true));
        });
        return 0;
    }

    private static byte[] downmixStereo16ToMono(byte[] stereoPcm) {
        int frames = stereoPcm.length / 4;
        byte[] mono = new byte[frames * 2];
        for (int i = 0; i < frames; i++) {
            int bi = i * 4;
            int left = (stereoPcm[bi] & 0xFF) | (stereoPcm[bi + 1] << 8);
            int right = (stereoPcm[bi + 2] & 0xFF) | (stereoPcm[bi + 3] << 8);
            int avg = (left + right) >> 1;
            mono[i * 2] = (byte) (avg & 0xFF);
            mono[i * 2 + 1] = (byte) ((avg >>> 8) & 0xFF);
        }
        return mono;
    }

    private static DecodedPcm decodeOggOffThread(String soundId, long epoch, boolean monoOnly, byte[] bytes) {
        ByteBuffer nativeBuf = MemoryUtil.memAlloc(bytes.length);
        long decoder = 0L;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            nativeBuf.put(bytes).flip();
            decoder = STBVorbis.stb_vorbis_open_memory(nativeBuf, stack.mallocInt(1), null);
            if (decoder == 0L) return null;
            var info = STBVorbis.stb_vorbis_get_info(decoder, org.lwjgl.stb.STBVorbisInfo.malloc(stack));
            int channels = info.channels(), sampleRate = info.sample_rate();
            if (channels < 1 || channels > 2 || sampleRate <= 0) return null;

            // Decode in bounded chunks. stb_vorbis_decode_memory allocates the entire track before a limit can be checked.
            ShortBuffer samples = stack.mallocShort(4096);
            byte[] chunk = new byte[samples.capacity() * 2];
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(chunk.length);
            long decodedBytes = 0;
            boolean mix = monoOnly && channels == 2;
            while (true) {
                samples.clear();
                int frames = STBVorbis.stb_vorbis_get_samples_short_interleaved(decoder, channels, samples);
                if (frames <= 0) break;
                decodedBytes += (long) frames * channels * 2;
                if (decodedBytes > MAX_DECODED_PCM_BYTES) {
                    Bustling.LOGGER.warn("[Bustling] OGG PCM limit exceeded (24 MiB): {}", soundId);
                    return null;
                }
                int len = 0;
                for (int i = 0; i < frames * channels; i++) {
                    int value = samples.get(i);
                    if (mix) value = (value + samples.get(++i)) >> 1;
                    chunk[len++] = (byte) value;
                    chunk[len++] = (byte) (value >>> 8);
                }
                out.write(chunk, 0, len);
            }
            if (out.size() == 0) return null;
            int format = channels == 1 || mix ? AL10.AL_FORMAT_MONO16 : AL10.AL_FORMAT_STEREO16;
            return new DecodedPcm(soundId, epoch, monoOnly, out.toByteArray(), format, sampleRate, false);
        } finally {
            if (decoder != 0L) STBVorbis.stb_vorbis_close(decoder);
            MemoryUtil.memFree(nativeBuf);
        }
    }

    private static DecodedPcm decodeWavBytesOffThread(String soundId, long epoch, boolean monoOnly, byte[] fileBytes) throws Exception {
        try (AudioInputStream raw = AudioSystem.getAudioInputStream(new ByteArrayInputStream(fileBytes))) {
            AudioFormat base = raw.getFormat();
            int channels = Math.min(2, Math.max(1, base.getChannels()));
            int sampleRate = Math.round(base.getSampleRate());
            if (sampleRate <= 0) return null;
            AudioFormat target = new AudioFormat(
                    AudioFormat.Encoding.PCM_SIGNED,
                    base.getSampleRate(), 16, channels, channels * 2, base.getSampleRate(), false);
            try (AudioInputStream pcmStream = AudioSystem.getAudioInputStream(target, raw)) {
                byte[] pcmBytes = pcmStream.readNBytes((int) MAX_DECODED_PCM_BYTES + target.getFrameSize());
                if (pcmBytes.length == 0 || pcmBytes.length > MAX_DECODED_PCM_BYTES) {
                    Bustling.LOGGER.warn("[Bustling] 跳过超大 WAV 音频 {} (> 24 MiB PCM 上限)", soundId);
                    return null;
                }
                if (monoOnly && channels == 2) {
                    return new DecodedPcm(soundId, epoch, true, downmixStereo16ToMono(pcmBytes), AL10.AL_FORMAT_MONO16, sampleRate, false);
                }
                int format = channels == 1 ? AL10.AL_FORMAT_MONO16 : AL10.AL_FORMAT_STEREO16;
                return new DecodedPcm(soundId, epoch, monoOnly, pcmBytes, format, sampleRate, false);
            }
        }
    }

    private static final class FieldVanillaSound extends AbstractTickableSoundInstance {
        private volatile float targetVolume;
        private volatile float targetPitch;

        FieldVanillaSound(SoundEvent event, boolean loop, boolean spatial3d,
                          double sx, double sy, double sz, float initialVolume, float pitchVal) {
            super(event, SoundSource.AMBIENT, RandomSource.create());
            this.looping = loop;
            this.delay = 0;
            this.attenuation = SoundInstance.Attenuation.NONE;
            this.relative = !spatial3d;
            this.x = spatial3d ? sx : 0.0;
            this.y = spatial3d ? sy : 0.0;
            this.z = spatial3d ? sz : 0.0;
            this.targetPitch = Compat1201.clamp(pitchVal, 0.5f, 2.0f);
            this.pitch = this.targetPitch;
            this.targetVolume = Compat1201.clamp(initialVolume, 0.001f, 1.0f);
            this.volume = this.targetVolume;
        }

        void setLiveVolume(float vol) { this.targetVolume = Compat1201.clamp(vol, 0.0f, 1.0f); }
        void setLivePitch(float p) { this.targetPitch = Compat1201.clamp(p, 0.5f, 2.0f); }
        void setPos(double sx, double sy, double sz) { this.x = sx; this.y = sy; this.z = sz; }
        void stopNow() { this.stop(); }

        @Override
        public void tick() {
            if (this.targetVolume <= 0.001f) {
                this.volume = 0.0f;
                this.stop();
            } else {
                this.volume = this.targetVolume;
                this.pitch = this.targetPitch;
            }
        }
    }
}
