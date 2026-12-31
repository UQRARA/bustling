package dev.bustling;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.Direction;

/** Server-safe data definition, validation, scene presets, and acoustic helpers for the Sound Field Device (v3). */
public final class SoundDeviceData {
    public static final String TYPE = "sound_field";
    public static final String MODE_LOOP = "loop";
    public static final String MODE_ONCE = "once";

    // Physical mounting surface (where the lantern attaches)
    public static final String MOUNT_FLOOR = "floor";
    public static final String MOUNT_CEILING = "ceiling";
    public static final String MOUNT_NORTH = "north"; // attached to wall at -Z
    public static final String MOUNT_SOUTH = "south"; // attached to wall at +Z
    public static final String MOUNT_WEST = "west";   // attached to wall at -X
    public static final String MOUNT_EAST = "east";   // attached to wall at +X

    // Spatial sound field modes
    public static final String SPACE_ENVELOPE = "envelope"; // Smooth plateau surround envelope (default)
    public static final String SPACE_POINT3D = "point3d";   // True 3D mono directional OpenAL source
    public static final String SPACE_ZONE = "zone";         // Binds to enclosing region/path/district contour

    // Time & weather schedule presets
    public static final String SCHED_ALWAYS = "always";
    public static final String SCHED_DAY = "day";
    public static final String SCHED_NIGHT = "night";
    public static final String SCHED_DAWN = "dawn";
    public static final String SCHED_DUSK = "dusk";
    public static final String SCHED_RAIN = "rain";
    public static final String SCHED_CLEAR = "clear";
    public static final String SCHED_THUNDER = "thunder";

    // Redstone analog behavior modes
    public static final String REDSTONE_VOLUME = "volume"; // 0..15 linear volume scaling (default)
    public static final String REDSTONE_TIERED = "tiered"; // Low / Mid / High acoustic tier + gentle pitch & alert boost

    // 3D random event sprinkle vertical placement layer
    public static final String LAYER_GROUND = "ground"; // Street / actor-attached level (default)
    public static final String LAYER_HIGH = "high";     // Eaves / canopy / seabird / belltower upper layer
    public static final String LAYER_MIXED = "mixed";   // Balanced ground + upper layer

    public static final double RESET_RADIUS = 24.0;
    public static final double MIN_RADIUS = 4.0;
    public static final double MAX_RADIUS = 128.0;
    public static final double RESET_VOLUME = 1.0;
    public static final double RESET_PITCH = 1.0;
    public static final double MIN_PITCH = 0.5;
    public static final double MAX_PITCH = 2.0;
    public static final double DEFAULT_EVENT_INTERVAL = 12.0;
    public static final double MIN_EVENT_INTERVAL = 3.0;
    public static final double MAX_EVENT_INTERVAL = 60.0;
    public static final int MAX_EVENT_SOUNDS = 6;
    public static final int MAX_NODE_INDEX = 999;

    /** Standard one-letter shared spatial channels (A1, A2... / B1, B2...). */
    public static final String[] STANDARD_CHANNELS = {"A", "B", "C", "D", "E", "F", "G", "H"};

    private static final int[] STANDARD_CHANNEL_COLORS = {
            0x45D6C8, // A: Teal
            0xE5B24C, // B: Brass Amber
            0x5EA8F0, // C: Sky Blue
            0xB57CF2, // D: Amethyst
            0xEA6E6E, // E: Coral Red
            0x68D17B, // F: Emerald
            0xEF944C, // G: Warm Copper
            0xC7D4E4  // H: Zinc Silver
    };

    /** Curated one-click living-city acoustic scene presets (all using isolated built-in default pack). */
    public record ScenePreset(
            String id,
            String mainSound,
            String nightSound,
            String alertSound,
            List<String> eventSounds,
            double eventInterval,
            double radius,
            double volume,
            double pitch,
            String spaceMode,
            String schedule,
            String sprinkleLayer,
            boolean occlusion,
            boolean reverb,
            boolean directional,
            boolean crowdLink,
            String redstoneMode,
            String defaultChannel
    ) {}

    public static final List<ScenePreset> PRESETS = List.of(
            new ScenePreset(
                    "market",
                    "builtin:ambient/market_square.ogg",
                    "builtin:ambient/night_town.ogg",
                    "builtin:signal/war_horn.ogg",
                    List.of("builtin:crowd/plaza_murmur.ogg", "builtin:crowd/cobble_footsteps.ogg", "builtin:signal/brass_chime.ogg"),
                    10.0, 32.0, 0.90, 1.0,
                    SPACE_ZONE, SCHED_ALWAYS, LAYER_GROUND,
                    true, true, false, true, REDSTONE_VOLUME, "market"
            ),
            new ScenePreset(
                    "tavern",
                    "builtin:ambient/medieval_tavern.ogg",
                    "",
                    "builtin:signal/brass_chime.ogg",
                    List.of("builtin:crowd/plaza_murmur.ogg", "builtin:signal/brass_chime.ogg"),
                    14.0, 16.0, 0.88, 1.0,
                    SPACE_ENVELOPE, SCHED_ALWAYS, LAYER_GROUND,
                    true, true, false, true, REDSTONE_VOLUME, "tavern"
            ),
            new ScenePreset(
                    "harbor",
                    "builtin:ambient/harbor_breeze.ogg",
                    "builtin:ambient/night_town.ogg",
                    "builtin:signal/steam_whistle.ogg",
                    List.of("builtin:signal/town_bell.ogg", "builtin:signal/steam_whistle.ogg"),
                    18.0, 40.0, 0.92, 1.0,
                    SPACE_ZONE, SCHED_ALWAYS, LAYER_MIXED,
                    true, true, false, false, REDSTONE_VOLUME, "harbor"
            ),
            new ScenePreset(
                    "workshop",
                    "builtin:mechanical/cogwheel_workshop.ogg",
                    "builtin:mechanical/steam_boiler.ogg",
                    "builtin:signal/steam_whistle.ogg",
                    List.of("builtin:mechanical/smithy_forge.ogg", "builtin:signal/steam_whistle.ogg", "builtin:signal/brass_chime.ogg"),
                    12.0, 20.0, 0.85, 1.0,
                    SPACE_POINT3D, SCHED_ALWAYS, LAYER_GROUND,
                    true, true, true, false, REDSTONE_TIERED, "workshop"
            ),
            new ScenePreset(
                    "rain_town",
                    "builtin:ambient/night_town.ogg",
                    "",
                    "",
                    List.of("builtin:crowd/cobble_footsteps.ogg", "builtin:signal/town_bell.ogg"),
                    16.0, 32.0, 0.82, 0.96,
                    SPACE_ENVELOPE, SCHED_RAIN, LAYER_MIXED,
                    true, true, false, false, REDSTONE_VOLUME, "rain"
            ),
            new ScenePreset(
                    "barracks",
                    "builtin:crowd/patrol_march.ogg",
                    "builtin:ambient/night_town.ogg",
                    "builtin:signal/war_horn.ogg",
                    List.of("builtin:crowd/cavalry_trot.ogg", "builtin:signal/town_bell.ogg"),
                    13.0, 28.0, 0.90, 1.0,
                    SPACE_ZONE, SCHED_ALWAYS, LAYER_GROUND,
                    true, true, false, true, REDSTONE_VOLUME, "barracks"
            ),
            new ScenePreset(
                    "clocktower",
                    "builtin:mechanical/clockwork_tower.ogg",
                    "",
                    "builtin:signal/town_bell.ogg",
                    List.of("builtin:signal/town_bell.ogg", "builtin:signal/brass_chime.ogg"),
                    24.0, 48.0, 0.92, 1.0,
                    SPACE_POINT3D, SCHED_ALWAYS, LAYER_HIGH,
                    true, true, false, false, REDSTONE_TIERED, "clocktower"
            )
    );

    private SoundDeviceData() {}

    public static boolean isSoundDevice(CrowdData.Emitter emitter) {
        return emitter != null && TYPE.equals(emitter.type);
    }

    public static boolean isAnyDevice(CrowdData.Emitter emitter) {
        return DiffuserData.isDiffuser(emitter) || isSoundDevice(emitter);
    }

    public static boolean isDeviceId(String id) {
        return id != null && (id.startsWith("diffuser:") || id.startsWith("sound:"));
    }

    public static String key(String dimension, int x, int y, int z) {
        return "sound:" + dimension + "/" + x + "/" + y + "/" + z;
    }

    /** Maps the clicked face of the supporting neighbor block to the Sound Device's physical mount surface. */
    public static String mountFromClickedFace(Direction clickedFace) {
        if (clickedFace == null) return MOUNT_FLOOR;
        return switch (clickedFace) {
            case UP -> MOUNT_FLOOR;
            case DOWN -> MOUNT_CEILING;
            case NORTH -> MOUNT_SOUTH; // clicked North face -> wall is to the South (+Z)
            case SOUTH -> MOUNT_NORTH; // clicked South face -> wall is to the North (-Z)
            case EAST -> MOUNT_WEST;   // clicked East face -> wall is to the West (-X)
            case WEST -> MOUNT_EAST;   // clicked West face -> wall is to the East (+X)
        };
    }

    /** Outward acoustic projection unit vector pointing away from the physical mount surface. */
    public static float[] mountDirectionVector(String mount) {
        String m = sanitizeMount(mount);
        if (m == null) return new float[]{0.0f, 1.0f, 0.0f};
        return switch (m) {
            case MOUNT_NORTH -> new float[]{0.0f, 0.0f, 1.0f};  // mounted on -Z wall, projects +Z
            case MOUNT_SOUTH -> new float[]{0.0f, 0.0f, -1.0f}; // mounted on +Z wall, projects -Z
            case MOUNT_WEST -> new float[]{1.0f, 0.0f, 0.0f};   // mounted on -X wall, projects +X
            case MOUNT_EAST -> new float[]{-1.0f, 0.0f, 0.0f};  // mounted on +X wall, projects -X
            case MOUNT_CEILING -> new float[]{0.0f, -1.0f, 0.0f};
            default -> new float[]{0.0f, 1.0f, 0.0f};
        };
    }

    public static String sanitizeMount(String raw) {
        if (raw == null || raw.isBlank()) return null;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case MOUNT_FLOOR -> MOUNT_FLOOR;
            case MOUNT_CEILING -> MOUNT_CEILING;
            case MOUNT_NORTH -> MOUNT_NORTH;
            case MOUNT_SOUTH -> MOUNT_SOUTH;
            case MOUNT_WEST -> MOUNT_WEST;
            case MOUNT_EAST -> MOUNT_EAST;
            default -> null;
        };
    }

    public static String sanitizeSpace(String raw) {
        if (raw == null || raw.isBlank()) return SPACE_ENVELOPE;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case SPACE_POINT3D -> SPACE_POINT3D;
            case SPACE_ZONE -> SPACE_ZONE;
            default -> SPACE_ENVELOPE;
        };
    }

    public static String sanitizeSchedule(String raw) {
        if (raw == null || raw.isBlank()) return SCHED_ALWAYS;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case SCHED_DAY -> SCHED_DAY;
            case SCHED_NIGHT -> SCHED_NIGHT;
            case SCHED_DAWN -> SCHED_DAWN;
            case SCHED_DUSK -> SCHED_DUSK;
            case SCHED_RAIN -> SCHED_RAIN;
            case SCHED_CLEAR -> SCHED_CLEAR;
            case SCHED_THUNDER -> SCHED_THUNDER;
            default -> SCHED_ALWAYS;
        };
    }

    public static String sanitizeRedstoneMode(String raw) {
        if (raw == null || raw.isBlank()) return REDSTONE_VOLUME;
        return REDSTONE_TIERED.equalsIgnoreCase(raw.trim()) ? REDSTONE_TIERED : REDSTONE_VOLUME;
    }

    public static String sanitizeSprinkleLayer(String raw) {
        if (raw == null || raw.isBlank()) return LAYER_GROUND;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case LAYER_HIGH -> LAYER_HIGH;
            case LAYER_MIXED -> LAYER_MIXED;
            default -> LAYER_GROUND;
        };
    }

    public static String sanitizeChannel(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return "";
        if (trimmed.length() > 32) trimmed = trimmed.substring(0, 32);
        // Normalize single-letter standard channel names (a..h -> A..H)
        if (trimmed.length() == 1) {
            char up = Character.toUpperCase(trimmed.charAt(0));
            if (up >= 'A' && up <= 'H') return STANDARD_CHANNELS[up - 'A'];
        }
        return trimmed;
    }

    public static boolean isStandardChannel(String raw) {
        String c = sanitizeChannel(raw);
        return c.length() == 1 && c.charAt(0) >= 'A' && c.charAt(0) <= 'H';
    }

    /** Returns a distinct Create-palette accent RGB for standard A..H channels (or deterministic tint for custom names). */
    public static int channelColor(String raw) {
        String c = sanitizeChannel(raw);
        if (c.isEmpty()) return 0x45D6C8;
        if (c.length() == 1 && c.charAt(0) >= 'A' && c.charAt(0) <= 'H') {
            return STANDARD_CHANNEL_COLORS[c.charAt(0) - 'A'];
        }
        int h = Math.floorMod(c.toLowerCase(Locale.ROOT).hashCode(), STANDARD_CHANNEL_COLORS.length);
        return STANDARD_CHANNEL_COLORS[h];
    }

    public static int nodeIndex(CrowdData.Emitter emitter) {
        if (emitter == null || emitter.soundNodeIndex == null) return 0;
        int idx = emitter.soundNodeIndex;
        return (idx >= 1 && idx <= MAX_NODE_INDEX) ? idx : 0;
    }

    /** Concise human-readable node code such as "A1", "A2", "B1" (or "market-1" for custom channels). */
    public static String nodeLabel(CrowdData.Emitter emitter) {
        if (emitter == null) return "";
        String ch = channel(emitter);
        int idx = nodeIndex(emitter);
        if (ch.isEmpty()) return idx > 0 ? ("#" + idx) : "";
        if (idx <= 0) return ch;
        return isStandardChannel(ch) ? (ch + idx) : (ch + "-" + idx);
    }

    /** Smallest unused positive node index (1, 2, 3...) within the given dimension and channel, or 0 when full. */
    public static int nextFreeNodeIndex(List<CrowdData.Emitter> emitters, String dim, String channel, CrowdData.Emitter exclude) {
        String ch = sanitizeChannel(channel);
        if (ch.isEmpty() || emitters == null) return 1;
        boolean[] used = new boolean[MAX_NODE_INDEX + 2];
        for (CrowdData.Emitter e : emitters) {
            if (e == null || e == exclude || !isSoundDevice(e)) continue;
            if (dim != null && !dim.equals(e.dim)) continue;
            if (!ch.equalsIgnoreCase(channel(e))) continue;
            int idx = nodeIndex(e);
            if (idx >= 1 && idx <= MAX_NODE_INDEX) used[idx] = true;
        }
        for (int i = 1; i <= MAX_NODE_INDEX; i++) {
            if (!used[i]) return i;
        }
        // refresh() normalizes 0 to null. Never assign a second node the last occupied number.
        return 0;
    }

    /** Finds the best existing configured node in (dim, channel) to inherit shared soundscape settings from. */
    public static CrowdData.Emitter findChannelTemplate(List<CrowdData.Emitter> emitters, String dim, String channel, CrowdData.Emitter exclude) {
        String ch = sanitizeChannel(channel);
        if (ch.isEmpty() || emitters == null) return null;
        CrowdData.Emitter fallback = null;
        CrowdData.Emitter bestConfigured = null;
        int bestIdx = Integer.MAX_VALUE;
        for (CrowdData.Emitter e : emitters) {
            if (e == null || e == exclude || !isSoundDevice(e)) continue;
            if (dim != null && !dim.equals(e.dim)) continue;
            if (!ch.equalsIgnoreCase(channel(e))) continue;
            if (fallback == null) fallback = e;
            boolean hasAny = !sanitizeSoundId(e.soundId).isEmpty()
                    || !nightSoundId(e).isEmpty()
                    || !eventSounds(e).isEmpty();
            int idx = nodeIndex(e);
            int rank = idx > 0 ? idx : Integer.MAX_VALUE - 1;
            if (hasAny && (bestConfigured == null || rank < bestIdx)) {
                bestConfigured = e;
                bestIdx = rank;
            }
        }
        return bestConfigured != null ? bestConfigured : fallback;
    }

    /** Lists all Sound Field Devices in (dim, channel) sorted cleanly by node index (A1, A2, A3...). */
    public static List<CrowdData.Emitter> channelMembers(List<CrowdData.Emitter> emitters, String dim, String channel) {
        return channelMembers(emitters, dim, channel, null);
    }

    static List<CrowdData.Emitter> channelMembers(List<CrowdData.Emitter> emitters, String dim, String channel, int[] counts) {
        if (counts != null) java.util.Arrays.fill(counts, 0);
        String ch = sanitizeChannel(channel);
        List<CrowdData.Emitter> out = new ArrayList<>();
        if (ch.isEmpty() || emitters == null) return out;
        for (CrowdData.Emitter e : emitters) {
            if (e == null || !isSoundDevice(e)) continue;
            if (dim != null && !dim.equals(e.dim)) continue;
            String slot = channel(e);
            if (counts != null && slot.length() == 1) {
                int index = slot.charAt(0) - 'A';
                if (index >= 0 && index < counts.length) counts[index]++;
            }
            if (ch.equalsIgnoreCase(slot)) out.add(e);
        }
        out.sort((a, b) -> {
            int ia = nodeIndex(a);
            int ib = nodeIndex(b);
            if (ia != ib) {
                if (ia <= 0) return 1;
                if (ib <= 0) return -1;
                return Integer.compare(ia, ib);
            }
            return String.valueOf(a.id).compareTo(String.valueOf(b.id));
        });
        return out;
    }

    /** Copies all channel-shared spatial soundscape properties while preserving target position, mount, and node number. */
    public static void applySharedChannelSettings(CrowdData.Emitter target, CrowdData.Emitter source, boolean copyRadius) {
        if (target == null || source == null || target == source) return;
        target.soundId = source.soundId;
        target.soundNightId = source.soundNightId;
        target.soundFallbackId = source.soundFallbackId;
        target.soundMode = source.soundMode;
        target.soundVolume = source.soundVolume;
        if (copyRadius) target.soundRadius = source.soundRadius;
        target.soundPitch = source.soundPitch;
        target.soundSpace = source.soundSpace;
        target.soundOcclusion = source.soundOcclusion;
        target.soundReverb = source.soundReverb;
        target.soundDirectional = source.soundDirectional;
        target.soundEvents = source.soundEvents == null ? null : new ArrayList<>(source.soundEvents);
        target.soundEventInterval = source.soundEventInterval;
        target.soundSprinkleLayer = source.soundSprinkleLayer;
        target.soundCrowdLink = source.soundCrowdLink;
        target.soundAlertId = source.soundAlertId;
        target.soundSchedule = source.soundSchedule;
        target.soundRedstoneMode = source.soundRedstoneMode;
        refresh(target);
    }

    /** Pushes source's shared acoustic configuration to all peer nodes in the same channel. */
    public static int syncChannelPeers(List<CrowdData.Emitter> emitters, CrowdData.Emitter source, boolean syncRadius) {
        if (emitters == null || source == null || !isSoundDevice(source)) return 0;
        String ch = channel(source);
        if (ch.isEmpty()) return 0;
        int count = 0;
        for (CrowdData.Emitter peer : emitters) {
            if (peer == null || peer == source || !isSoundDevice(peer)) continue;
            if (source.dim != null && !source.dim.equals(peer.dim)) continue;
            if (!ch.equalsIgnoreCase(channel(peer))) continue;
            applySharedChannelSettings(peer, source, syncRadius);
            count++;
        }
        return count;
    }

    /** Assigns target to newChannel, allocates next free node number (e.g. A1/A2/B1), and optionally inherits channel template. */
    public static void assignChannelAndNumber(List<CrowdData.Emitter> emitters, CrowdData.Emitter target,
                                              String newChannel, boolean inheritTemplate) {
        if (target == null || !isSoundDevice(target)) return;
        String ch = sanitizeChannel(newChannel);
        if (ch.isEmpty()) {
            target.soundChannel = "";
            target.soundNodeIndex = null;
            refresh(target);
            return;
        }
        boolean sameChannel = ch.equalsIgnoreCase(channel(target));
        target.soundChannel = ch;
        if (!sameChannel || nodeIndex(target) <= 0) {
            target.soundNodeIndex = nextFreeNodeIndex(emitters, target.dim, ch, target);
        }
        if (inheritTemplate && !sameChannel) {
            CrowdData.Emitter tmpl = findChannelTemplate(emitters, target.dim, ch, target);
            if (tmpl != null) {
                applySharedChannelSettings(target, tmpl, true);
            }
        }
        refresh(target);
    }

    public static CrowdData.Emitter create(String dimension, int x, int y, int z) {
        return create(dimension, x, y, z, MOUNT_FLOOR);
    }

    public static CrowdData.Emitter create(String dimension, int x, int y, int z, String mount) {
        var emitter = new CrowdData.Emitter(key(dimension, x, y, z), TYPE);
        emitter.dim = dimension;
        emitter.a = new double[]{x + 0.5, y + 1.0, z + 0.5};
        emitter.b = emitter.a.clone();
        emitter.enabled = true;
        emitter.redstoneControlled = false;
        emitter.soundMount = sanitizeMount(mount);
        reset(emitter);
        return emitter;
    }

    public static void reset(CrowdData.Emitter emitter) {
        if (emitter == null) return;
        emitter.soundId = "";
        emitter.soundNightId = "";
        emitter.soundFallbackId = "";
        emitter.soundMode = MODE_LOOP;
        emitter.soundVolume = RESET_VOLUME;
        emitter.soundRadius = RESET_RADIUS;
        emitter.soundPitch = RESET_PITCH;
        emitter.soundSpace = SPACE_ENVELOPE;
        emitter.soundOcclusion = Boolean.TRUE;
        emitter.soundReverb = Boolean.TRUE;
        emitter.soundDirectional = Boolean.FALSE;
        emitter.soundEvents = null;
        emitter.soundEventInterval = DEFAULT_EVENT_INTERVAL;
        emitter.soundSprinkleLayer = LAYER_GROUND;
        emitter.soundCrowdLink = Boolean.FALSE;
        emitter.soundAlertId = "";
        emitter.soundSchedule = SCHED_ALWAYS;
        emitter.soundRedstoneMode = REDSTONE_VOLUME;
        emitter.soundChannel = "";
        emitter.soundNodeIndex = null;
        refresh(emitter);
    }

    public static boolean applyPreset(CrowdData.Emitter emitter, String presetId) {
        if (emitter == null || presetId == null) return false;
        for (ScenePreset p : PRESETS) {
            if (p.id().equalsIgnoreCase(presetId)) {
                emitter.soundId = p.mainSound();
                emitter.soundNightId = p.nightSound();
                emitter.soundAlertId = p.alertSound();
                emitter.soundFallbackId = p.mainSound();
                emitter.soundMode = MODE_LOOP;
                emitter.soundEvents = p.eventSounds().isEmpty() ? null : new ArrayList<>(p.eventSounds());
                emitter.soundEventInterval = p.eventInterval();
                emitter.soundRadius = p.radius();
                emitter.soundVolume = p.volume();
                emitter.soundPitch = p.pitch();
                emitter.soundSpace = p.spaceMode();
                emitter.soundSchedule = p.schedule();
                emitter.soundSprinkleLayer = p.sprinkleLayer();
                emitter.soundOcclusion = p.occlusion();
                emitter.soundReverb = p.reverb();
                emitter.soundDirectional = p.directional();
                emitter.soundCrowdLink = p.crowdLink();
                emitter.soundRedstoneMode = p.redstoneMode();
                if (emitter.soundChannel == null || emitter.soundChannel.isBlank()) {
                    emitter.soundChannel = p.defaultChannel();
                }
                refresh(emitter);
                return true;
            }
        }
        return false;
    }

    public static void refresh(CrowdData.Emitter emitter) {
        if (emitter == null) return;
        emitter.soundId = sanitizeSoundId(emitter.soundId);
        emitter.soundNightId = sanitizeSoundId(emitter.soundNightId);
        emitter.soundFallbackId = sanitizeSoundId(emitter.soundFallbackId);
        emitter.soundMode = MODE_ONCE.equalsIgnoreCase(emitter.soundMode) ? MODE_ONCE : MODE_LOOP;
        double vol = emitter.soundVolume == null || !Double.isFinite(emitter.soundVolume)
                ? RESET_VOLUME : Compat1201.clamp(emitter.soundVolume, 0.0, 1.0);
        double rad = emitter.soundRadius == null || !Double.isFinite(emitter.soundRadius)
                ? RESET_RADIUS : Compat1201.clamp(emitter.soundRadius, MIN_RADIUS, MAX_RADIUS);
        double pitch = emitter.soundPitch == null || !Double.isFinite(emitter.soundPitch)
                ? RESET_PITCH : Compat1201.clamp(emitter.soundPitch, MIN_PITCH, MAX_PITCH);
        emitter.soundVolume = vol;
        emitter.soundRadius = rad;
        emitter.soundPitch = Math.round(pitch * 100.0) / 100.0;
        emitter.soundMount = sanitizeMount(emitter.soundMount);
        emitter.soundSpace = sanitizeSpace(emitter.soundSpace);
        if (emitter.soundOcclusion == null) emitter.soundOcclusion = Boolean.TRUE;
        if (emitter.soundReverb == null) emitter.soundReverb = Boolean.TRUE;
        if (emitter.soundDirectional == null) emitter.soundDirectional = Boolean.FALSE;
        if (emitter.soundCrowdLink == null) emitter.soundCrowdLink = Boolean.FALSE;
        emitter.soundAlertId = sanitizeSoundId(emitter.soundAlertId);
        emitter.soundSchedule = sanitizeSchedule(emitter.soundSchedule);
        emitter.soundRedstoneMode = sanitizeRedstoneMode(emitter.soundRedstoneMode);
        emitter.soundSprinkleLayer = sanitizeSprinkleLayer(emitter.soundSprinkleLayer);
        emitter.soundChannel = sanitizeChannel(emitter.soundChannel);
        if (emitter.soundNodeIndex != null) {
            if (emitter.soundNodeIndex < 1 || emitter.soundNodeIndex > MAX_NODE_INDEX) {
                emitter.soundNodeIndex = null;
            }
        }
        double iv = emitter.soundEventInterval == null || !Double.isFinite(emitter.soundEventInterval)
                ? DEFAULT_EVENT_INTERVAL : Compat1201.clamp(emitter.soundEventInterval, MIN_EVENT_INTERVAL, MAX_EVENT_INTERVAL);
        emitter.soundEventInterval = iv;
        if (emitter.soundEvents != null) {
            List<String> clean = new ArrayList<>(MAX_EVENT_SOUNDS);
            for (String raw : emitter.soundEvents) {
                String s = sanitizeSoundId(raw);
                if (!s.isEmpty() && !clean.contains(s) && clean.size() < MAX_EVENT_SOUNDS) {
                    clean.add(s);
                }
            }
            emitter.soundEvents = clean.isEmpty() ? null : clean;
        }
        emitter.count = 0;
        emitter.density = 0;
        emitter.densityExact = null;
        if (emitter.a != null && emitter.a.length == 3) {
            emitter.b = emitter.a.clone();
        }
    }

    public static String sanitizeSoundId(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim().replace('\\', '/');
        if (trimmed.length() > 200 || trimmed.contains("..")) return "";
        return trimmed;
    }

    public static boolean valid(CrowdData.Emitter emitter) {
        if (emitter == null || emitter.dim == null || emitter.a == null || emitter.a.length != 3) return false;
        double x = emitter.a[0], y = emitter.a[1], z = emitter.a[2];
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return false;
        if (x != Math.floor(x) + 0.5 || y != Math.floor(y) || z != Math.floor(z) + 0.5) return false;
        if (!key(emitter.dim, (int) Math.floor(x), (int) y - 1, (int) Math.floor(z)).equals(emitter.id)) return false;
        if (emitter.soundId != null && (emitter.soundId.length() > 200 || emitter.soundId.contains(".."))) return false;
        if (emitter.soundNightId != null && (emitter.soundNightId.length() > 200 || emitter.soundNightId.contains(".."))) return false;
        if (emitter.soundFallbackId != null && (emitter.soundFallbackId.length() > 200 || emitter.soundFallbackId.contains(".."))) return false;
        if (emitter.soundAlertId != null && (emitter.soundAlertId.length() > 200 || emitter.soundAlertId.contains(".."))) return false;
        if (emitter.soundVolume != null && (!Double.isFinite(emitter.soundVolume)
                || emitter.soundVolume < 0.0 || emitter.soundVolume > 1.0)) return false;
        if (emitter.soundRadius != null && (!Double.isFinite(emitter.soundRadius)
                || emitter.soundRadius < MIN_RADIUS || emitter.soundRadius > MAX_RADIUS)) return false;
        if (emitter.soundPitch != null && (!Double.isFinite(emitter.soundPitch)
                || emitter.soundPitch < MIN_PITCH || emitter.soundPitch > MAX_PITCH)) return false;
        if (emitter.soundEventInterval != null && (!Double.isFinite(emitter.soundEventInterval)
                || emitter.soundEventInterval < MIN_EVENT_INTERVAL || emitter.soundEventInterval > MAX_EVENT_INTERVAL)) return false;
        if (emitter.soundChannel != null && emitter.soundChannel.length() > 40) return false;
        if (emitter.soundNodeIndex != null && (emitter.soundNodeIndex < 1 || emitter.soundNodeIndex > MAX_NODE_INDEX)) return false;
        if (emitter.soundEvents != null) {
            if (emitter.soundEvents.size() > MAX_EVENT_SOUNDS) return false;
            for (String s : emitter.soundEvents) {
                if (s != null && (s.length() > 200 || s.contains(".."))) return false;
            }
        }
        return true;
    }

    public static boolean isLoop(CrowdData.Emitter emitter) {
        return emitter == null || !MODE_ONCE.equalsIgnoreCase(emitter.soundMode);
    }

    public static String spaceMode(CrowdData.Emitter emitter) {
        return emitter == null ? SPACE_ENVELOPE : sanitizeSpace(emitter.soundSpace);
    }

    public static boolean occlusionEnabled(CrowdData.Emitter emitter) {
        return emitter == null || !Boolean.FALSE.equals(emitter.soundOcclusion);
    }

    public static boolean reverbEnabled(CrowdData.Emitter emitter) {
        return emitter == null || !Boolean.FALSE.equals(emitter.soundReverb);
    }

    public static boolean directionalEnabled(CrowdData.Emitter emitter) {
        return emitter != null && Boolean.TRUE.equals(emitter.soundDirectional);
    }

    public static boolean crowdLinked(CrowdData.Emitter emitter) {
        return emitter != null && Boolean.TRUE.equals(emitter.soundCrowdLink);
    }

    public static String schedule(CrowdData.Emitter emitter) {
        return emitter == null ? SCHED_ALWAYS : sanitizeSchedule(emitter.soundSchedule);
    }

    public static String redstoneMode(CrowdData.Emitter emitter) {
        return emitter == null ? REDSTONE_VOLUME : sanitizeRedstoneMode(emitter.soundRedstoneMode);
    }

    public static String sprinkleLayer(CrowdData.Emitter emitter) {
        return emitter == null ? LAYER_GROUND : sanitizeSprinkleLayer(emitter.soundSprinkleLayer);
    }

    public static String channel(CrowdData.Emitter emitter) {
        return emitter == null ? "" : sanitizeChannel(emitter.soundChannel);
    }

    public static String nightSoundId(CrowdData.Emitter emitter) {
        return emitter == null ? "" : sanitizeSoundId(emitter.soundNightId);
    }

    public static String fallbackSoundId(CrowdData.Emitter emitter) {
        return emitter == null ? "" : sanitizeSoundId(emitter.soundFallbackId);
    }

    public static String alertSoundId(CrowdData.Emitter emitter) {
        return emitter == null ? "" : sanitizeSoundId(emitter.soundAlertId);
    }

    public static List<String> eventSounds(CrowdData.Emitter emitter) {
        if (emitter == null || emitter.soundEvents == null || emitter.soundEvents.isEmpty()) return List.of();
        return emitter.soundEvents;
    }

    public static double eventIntervalSeconds(CrowdData.Emitter emitter) {
        if (emitter == null || emitter.soundEventInterval == null || !Double.isFinite(emitter.soundEventInterval)) {
            return DEFAULT_EVENT_INTERVAL;
        }
        return Compat1201.clamp(emitter.soundEventInterval, MIN_EVENT_INTERVAL, MAX_EVENT_INTERVAL);
    }

    public static double baseVolume(CrowdData.Emitter emitter) {
        if (emitter == null || emitter.soundVolume == null || !Double.isFinite(emitter.soundVolume)) {
            return RESET_VOLUME;
        }
        return Compat1201.clamp(emitter.soundVolume, 0.0, 1.0);
    }

    public static double basePitch(CrowdData.Emitter emitter) {
        if (emitter == null || emitter.soundPitch == null || !Double.isFinite(emitter.soundPitch)) {
            return RESET_PITCH;
        }
        return Compat1201.clamp(emitter.soundPitch, MIN_PITCH, MAX_PITCH);
    }

    public static double radius(CrowdData.Emitter emitter) {
        if (emitter == null || emitter.soundRadius == null || !Double.isFinite(emitter.soundRadius)) {
            return RESET_RADIUS;
        }
        return Compat1201.clamp(emitter.soundRadius, MIN_RADIUS, MAX_RADIUS);
    }

    /** Effective volume factoring in redstone mode (0..15 linear vs Low/Mid/High tiered response). */
    public static float effectiveVolume(CrowdData.Emitter emitter) {
        if (emitter == null) return 0.0f;
        double base = baseVolume(emitter);
        if (base <= 0.001) return 0.0f;
        if (Boolean.TRUE.equals(emitter.redstoneControlled)) {
            int power = Compat1201.clamp(emitter.redstonePower, 0, 15);
            if (power <= 0 || !emitter.enabled) return 0.0f;
            if (REDSTONE_TIERED.equals(redstoneMode(emitter))) {
                // Tier 1 (1..5): gentle idle 55%; Tier 2 (6..10): nominal 85%; Tier 3 (11..15): peak 100%
                double tierGain = power <= 5 ? 0.55 : (power <= 10 ? 0.85 : 1.0);
                return (float) (base * tierGain);
            }
            return (float) (base * (power / 15.0));
        }
        return emitter.enabled ? (float) base : 0.0f;
    }

    /** Effective pitch factoring in base pitch and optional redstone tiered RPM-style pitch shift. */
    public static float effectivePitch(CrowdData.Emitter emitter) {
        double p = basePitch(emitter);
        if (emitter != null && Boolean.TRUE.equals(emitter.redstoneControlled)
                && REDSTONE_TIERED.equals(redstoneMode(emitter))) {
            int power = Compat1201.clamp(emitter.redstonePower, 0, 15);
            if (power > 0) {
                // Subtle mechanical speed feel: 0.88x at low power -> 1.00x at mid -> 1.14x at max power
                double mult = power <= 5 ? (0.86 + power * 0.015)
                        : (power <= 10 ? (0.94 + (power - 5) * 0.016) : (1.02 + (power - 10) * 0.024));
                p *= mult;
            }
        }
        return (float) Compat1201.clamp(p, MIN_PITCH, MAX_PITCH);
    }

    /** In redstone tiered mode, high power (12..15) smoothly nudges alert track blend when an alert track is configured. */
    public static float redstoneTierAlertMix(CrowdData.Emitter emitter) {
        if (emitter == null || !Boolean.TRUE.equals(emitter.redstoneControlled)) return 0.0f;
        if (!REDSTONE_TIERED.equals(redstoneMode(emitter))) return 0.0f;
        int power = Compat1201.clamp(emitter.redstonePower, 0, 15);
        if (power < 12) return 0.0f;
        return Compat1201.clamp((power - 11) / 4.0f, 0.0f, 1.0f);
    }

    /** Backward-compatible 3-arg schedule gate (delegates with thundering=false). */
    public static float scheduleTarget(String schedule, long dayTime, boolean raining) {
        return scheduleTarget(schedule, dayTime, raining, false);
    }

    /** Evaluates schedule gate (0.0..1.0) from Minecraft dayTime, rain, and thunder flags (server-safe, O(1)). */
    public static float scheduleTarget(String schedule, long dayTime, boolean raining, boolean thundering) {
        String s = sanitizeSchedule(schedule);
        long tod = Math.floorMod(dayTime, 24000L);
        return switch (s) {
            case SCHED_DAY -> (tod < 12500L || tod >= 23500L) ? 1.0f : 0.0f;
            case SCHED_NIGHT -> (tod >= 12500L && tod < 23500L) ? 1.0f : 0.0f;
            case SCHED_DAWN -> (tod >= 22500L || tod < 1200L) ? 1.0f : 0.0f;
            case SCHED_DUSK -> (tod >= 11500L && tod < 13800L) ? 1.0f : 0.0f;
            case SCHED_RAIN -> raining ? 1.0f : 0.0f;
            case SCHED_CLEAR -> raining ? 0.0f : 1.0f;
            case SCHED_THUNDER -> thundering ? 1.0f : 0.0f;
            default -> 1.0f;
        };
    }

    /** Smooth dusk/dawn crossfade weight for dual-track Day -> Night soundscapes (0.0 = day, 1.0 = night). */
    public static float nightMixTarget(long dayTime) {
        long tod = Math.floorMod(dayTime, 24000L);
        if (tod < 12000L) return 0.0f;
        if (tod < 13500L) {
            double t = (tod - 12000L) / 1500.0;
            return (float) (t * t * (3.0 - 2.0 * t));
        }
        if (tod < 22500L) return 1.0f;
        double t = (24000L - tod) / 1500.0;
        return (float) (t * t * (3.0 - 2.0 * t));
    }

    /** Gentle outdoor ambient ducking during rain/thunder unless schedule explicitly targets rain/thunder. */
    public static float rainOutdoorDuck(String schedule, boolean raining, boolean thundering, float listenerEnclosure) {
        if (!raining && !thundering) return 1.0f;
        String s = sanitizeSchedule(schedule);
        if (SCHED_RAIN.equals(s) || SCHED_THUNDER.equals(s)) return 1.0f;
        // Indoors (high enclosure) stays cozy and full; outdoors softens slightly so rain blends naturally
        float outdoor = Compat1201.clamp(1.0f - listenerEnclosure, 0.0f, 1.0f);
        float duck = thundering ? 0.24f : 0.14f;
        return Compat1201.clamp(1.0f - outdoor * duck, 0.72f, 1.0f);
    }

    /** Smooth crowd-density acoustic scaling curve: 0.18 (quiet empty street) -> 1.00 (>= 12 nearby actors). */
    public static float crowdDensityFactor(int nearbyActors) {
        return crowdEnergyFactor(nearbyActors, 0);
    }

    /** Enhanced crowd acoustic scaling factoring both density and running/panicking/combat agitation. */
    public static float crowdEnergyFactor(int nearbyActors, int agitatedActors) {
        if (nearbyActors <= 0) return 0.18f;
        double t = Compat1201.clamp(nearbyActors / 12.0, 0.0, 1.0);
        double smooth = t * t * (3.0 - 2.0 * t);
        double base = 0.18 + 0.82 * smooth;
        if (agitatedActors > 0) {
            double agRatio = Compat1201.clamp(agitatedActors / Math.max(3.0, nearbyActors * 0.5), 0.0, 1.0);
            base = Math.min(1.18, base + 0.18 * agRatio);
        }
        return (float) base;
    }

    public static void applySettings(CrowdData.Emitter target, CrowdData.Emitter source) {
        if (target == null || source == null) return;
        target.soundId = source.soundId;
        target.soundNightId = source.soundNightId;
        target.soundFallbackId = source.soundFallbackId;
        target.soundMode = source.soundMode;
        target.soundVolume = source.soundVolume;
        target.soundRadius = source.soundRadius;
        target.soundPitch = source.soundPitch;
        target.soundSpace = source.soundSpace;
        target.soundOcclusion = source.soundOcclusion;
        target.soundReverb = source.soundReverb;
        target.soundDirectional = source.soundDirectional;
        target.soundEvents = source.soundEvents == null ? null : new ArrayList<>(source.soundEvents);
        target.soundEventInterval = source.soundEventInterval;
        target.soundSprinkleLayer = source.soundSprinkleLayer;
        target.soundCrowdLink = source.soundCrowdLink;
        target.soundAlertId = source.soundAlertId;
        target.soundSchedule = source.soundSchedule;
        target.soundRedstoneMode = source.soundRedstoneMode;
        target.soundChannel = source.soundChannel;
        // Server edits carry the same device ID. A null index explicitly clears a previous assignment.
        // A clipboard snapshot has its own ID and must leave the destination number alone.
        if (source.soundNodeIndex != null || (target.id != null && target.id.equals(source.id))) {
            target.soundNodeIndex = source.soundNodeIndex;
        }
        if (source.redstoneControlled != null) {
            target.redstoneControlled = source.redstoneControlled;
        }
        // Preserve target's physical mount orientation unless target has none
        if (target.soundMount == null && source.soundMount != null) {
            target.soundMount = source.soundMount;
        }
        refresh(target);
    }
}
