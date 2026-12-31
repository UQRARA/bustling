package dev.bustling;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Standalone isolated unit & regression test suite for Sound Field Device v3 + A-H Channel System (compiled against Bustling-studio1). */
public final class SoundDeviceV3SelfTest {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
    }

    private static void approx(double actual, double expected, double eps, String msg) {
        if (Math.abs(actual - expected) > eps) {
            throw new AssertionError("FAIL: " + msg + " expected=" + expected + " actual=" + actual);
        }
    }

    public static void main(String[] args) {
        long t0 = System.nanoTime();

        // 1. Backward-compatible JSON deserialization of old v2 Emitter without v3 fields
        String legacyJson = """
                {
                  "emitters": [
                    {
                      "id": "sound:minecraft:overworld/10/64/20",
                      "type": "sound_field",
                      "dim": "minecraft:overworld",
                      "a": [10.5, 65.0, 20.5],
                      "b": [10.5, 65.0, 20.5],
                      "enabled": true,
                      "soundId": "builtin:ambient/market_square.ogg",
                      "soundMode": "loop",
                      "soundVolume": 0.85,
                      "soundRadius": 28.0,
                      "soundSpace": "zone",
                      "soundOcclusion": true,
                      "soundCrowdLink": true,
                      "soundSchedule": "day",
                      "soundChannel": "market"
                    }
                  ]
                }
                """;
        CrowdData.applyJson(legacyJson);
        check(CrowdData.EMITTERS.size() == 1, "Legacy JSON should deserialize 1 emitter");
        CrowdData.Emitter e = CrowdData.EMITTERS.get(0);
        SoundDeviceData.refresh(e);
        check(SoundDeviceData.valid(e), "Refreshed legacy emitter must be valid");
        check(SoundDeviceData.reverbEnabled(e), "Default soundReverb must be true");
        check(!SoundDeviceData.directionalEnabled(e), "Default soundDirectional must be false");
        approx(SoundDeviceData.basePitch(e), 1.0, 1e-6, "Default pitch must be 1.0");
        check(SoundDeviceData.REDSTONE_VOLUME.equals(SoundDeviceData.redstoneMode(e)), "Default redstone mode");
        check(SoundDeviceData.LAYER_GROUND.equals(SoundDeviceData.sprinkleLayer(e)), "Default sprinkle layer");
        check(SoundDeviceData.nodeIndex(e) == 0, "Legacy emitter without soundNodeIndex should report 0");

        // 2. All 7 built-in scene presets produce valid configs & valid built-in paths
        check(SoundDeviceData.PRESETS.size() == 7, "Expected 7 scene presets");
        for (SoundDeviceData.ScenePreset p : SoundDeviceData.PRESETS) {
            CrowdData.Emitter d = SoundDeviceData.create("minecraft:overworld", 0, 64, 0, SoundDeviceData.MOUNT_NORTH);
            check(SoundDeviceData.applyPreset(d, p.id()), "applyPreset " + p.id());
            check(SoundDeviceData.valid(d), "Preset " + p.id() + " must be valid");
            check(d.soundId.startsWith("builtin:"), "Preset " + p.id() + " main must use builtin pack");
            check(SoundDeviceData.MOUNT_NORTH.equals(d.soundMount), "applyPreset must preserve mount");
        }

        // 3. CopyTool full settings fidelity (via applySettings preserving target physical mount & node index)
        CrowdData.Emitter src = SoundDeviceData.create("minecraft:overworld", 1, 64, 1, SoundDeviceData.MOUNT_EAST);
        SoundDeviceData.applyPreset(src, "workshop");
        src.soundNightId = "builtin:ambient/night_town.ogg";
        src.soundFallbackId = "builtin:ambient/market_square.ogg";
        src.soundPitch = 1.25;
        src.soundDirectional = true;
        src.soundReverb = false;
        src.soundSprinkleLayer = SoundDeviceData.LAYER_HIGH;
        src.soundRedstoneMode = SoundDeviceData.REDSTONE_TIERED;
        src.soundChannel = "forge_lane";
        src.soundNodeIndex = 1;
        src.redstoneControlled = true;

        CrowdData.Emitter snap = new CrowdData.Emitter("sound-copy", SoundDeviceData.TYPE);
        SoundDeviceData.applySettings(snap, src);
        snap.soundMount = null;
        snap.soundNodeIndex = null;

        CrowdData.Emitter dst = SoundDeviceData.create("minecraft:overworld", 8, 64, 8, SoundDeviceData.MOUNT_WEST);
        dst.soundNodeIndex = 4;
        SoundDeviceData.applySettings(dst, snap);
        check(SoundDeviceData.MOUNT_WEST.equals(dst.soundMount), "Target physical mount must be preserved");
        check(SoundDeviceData.nodeIndex(dst) == 4, "Target nodeIndex must be preserved when snap.soundNodeIndex is null");
        check("builtin:ambient/night_town.ogg".equals(dst.soundNightId), "Copy soundNightId");
        check("builtin:ambient/market_square.ogg".equals(dst.soundFallbackId), "Copy soundFallbackId");
        approx(dst.soundPitch, 1.25, 1e-6, "Copy soundPitch");
        check(Boolean.TRUE.equals(dst.soundDirectional), "Copy soundDirectional");
        check(Boolean.FALSE.equals(dst.soundReverb), "Copy soundReverb");
        check(SoundDeviceData.LAYER_HIGH.equals(dst.soundSprinkleLayer), "Copy soundSprinkleLayer");
        check(SoundDeviceData.REDSTONE_TIERED.equals(dst.soundRedstoneMode), "Copy soundRedstoneMode");
        check("forge_lane".equals(dst.soundChannel), "Copy soundChannel");
        check(Boolean.TRUE.equals(dst.redstoneControlled), "Copy redstoneControlled");
        check(dst.soundEvents != null && dst.soundEvents.size() == 3, "Copy soundEvents");

        // 4. Schedules (including dawn/dusk/thunder) + smooth dusk/dawn night crossfade
        approx(SoundDeviceData.scheduleTarget(SoundDeviceData.SCHED_DAWN, 23000L, false, false), 1.0, 1e-6, "Dawn active at 23000");
        approx(SoundDeviceData.scheduleTarget(SoundDeviceData.SCHED_DAWN, 6000L, false, false), 0.0, 1e-6, "Dawn off at noon");
        approx(SoundDeviceData.scheduleTarget(SoundDeviceData.SCHED_DUSK, 12500L, false, false), 1.0, 1e-6, "Dusk active at 12500");
        approx(SoundDeviceData.scheduleTarget(SoundDeviceData.SCHED_THUNDER, 6000L, true, false), 0.0, 1e-6, "Thunder off in plain rain");
        approx(SoundDeviceData.scheduleTarget(SoundDeviceData.SCHED_THUNDER, 6000L, true, true), 1.0, 1e-6, "Thunder on in storm");
        approx(SoundDeviceData.nightMixTarget(6000L), 0.0, 1e-6, "Noon nightMix=0");
        approx(SoundDeviceData.nightMixTarget(12750L), 0.5, 1e-5, "Mid-dusk nightMix=0.5");
        approx(SoundDeviceData.nightMixTarget(18000L), 1.0, 1e-6, "Midnight nightMix=1");
        approx(SoundDeviceData.nightMixTarget(23250L), 0.5, 1e-5, "Mid-dawn nightMix=0.5");

        // 5. Redstone linear vs tiered volume/pitch/alert
        dst.soundVolume = 1.0;
        dst.soundPitch = 1.0;
        dst.redstoneControlled = true;
        dst.soundRedstoneMode = SoundDeviceData.REDSTONE_VOLUME;
        dst.redstonePower = 0;
        approx(SoundDeviceData.effectiveVolume(dst), 0.0, 1e-6, "Linear RS 0 = muted");
        dst.redstonePower = 15;
        approx(SoundDeviceData.effectiveVolume(dst), 1.0, 1e-6, "Linear RS 15 = full");

        dst.soundRedstoneMode = SoundDeviceData.REDSTONE_TIERED;
        dst.redstonePower = 3;
        float vLow = SoundDeviceData.effectiveVolume(dst);
        float pLow = SoundDeviceData.effectivePitch(dst);
        dst.redstonePower = 8;
        float vMid = SoundDeviceData.effectiveVolume(dst);
        float pMid = SoundDeviceData.effectivePitch(dst);
        dst.redstonePower = 15;
        float vHigh = SoundDeviceData.effectiveVolume(dst);
        float pHigh = SoundDeviceData.effectivePitch(dst);
        check(vLow < vMid && vMid < vHigh, "Tiered volume must increase monotonically");
        check(pLow < pMid && pMid < pHigh, "Tiered pitch must increase monotonically");
        approx(SoundDeviceData.redstoneTierAlertMix(dst), 1.0, 1e-6, "Tiered RS 15 alert boost = 1.0");

        // 6. Crowd density & agitation energy curve
        float c0 = SoundDeviceData.crowdEnergyFactor(0, 0);
        float c6 = SoundDeviceData.crowdEnergyFactor(6, 0);
        float c12 = SoundDeviceData.crowdEnergyFactor(12, 0);
        float c12Panic = SoundDeviceData.crowdEnergyFactor(12, 8);
        approx(c0, 0.18, 1e-5, "Empty street base");
        check(c0 < c6 && c6 < c12 && c12 < c12Panic, "Crowd energy monotonic with density & agitation");
        check(c12Panic <= 1.181f, "Crowd energy capped");

        // 7. Mount direction vectors & rain outdoor ducking
        float[] nDir = SoundDeviceData.mountDirectionVector(SoundDeviceData.MOUNT_NORTH);
        approx(nDir[2], 1.0, 1e-6, "North wall projects +Z");
        float[] eDir = SoundDeviceData.mountDirectionVector(SoundDeviceData.MOUNT_EAST);
        approx(eDir[0], -1.0, 1e-6, "East wall projects -X");
        check(SoundDeviceData.rainOutdoorDuck(SoundDeviceData.SCHED_ALWAYS, true, false, 0.0f)
                < SoundDeviceData.rainOutdoorDuck(SoundDeviceData.SCHED_ALWAYS, true, false, 0.9f),
                "Outdoors ducks more in rain than indoors");
        approx(SoundDeviceData.rainOutdoorDuck(SoundDeviceData.SCHED_RAIN, true, true, 0.0f), 1.0, 1e-6,
                "Rain-scheduled track never ducks in rain");

        // 8. Spatial attenuation & performance microbenchmark (100k ops)
        approx(SoundDevicePlayer.computeSpatialAttenuation(SoundDeviceData.SPACE_ENVELOPE, 5.0, 24.0, -1.0, 0.0), 1.0, 1e-6, "Plateau inside 45%");
        approx(SoundDevicePlayer.computeSpatialAttenuation(SoundDeviceData.SPACE_ZONE, 30.0, 24.0, 0.0, 2.0), 1.0, 1e-6, "Inside bound zone = 1.0");
        double acc = 0;
        for (int i = 0; i < 100_000; i++) {
            acc += SoundDevicePlayer.computeSpatialAttenuation(SoundDeviceData.SPACE_ENVELOPE, (i % 30), 24.0, -1.0, 0.0);
            acc += SoundDeviceData.nightMixTarget(i % 24000);
            acc += SoundDeviceData.crowdEnergyFactor(i % 16, i % 5);
        }
        check(acc > 0.0, "Benchmark accumulator non-zero");

        // 9. Round-trip JSON serialization of all v3 fields (including soundNodeIndex)
        e.soundChannel = "A";
        e.soundNodeIndex = 2;
        String outJson = CrowdData.toJson();
        CrowdData.EMITTERS.clear();
        CrowdData.applyJson(outJson);
        check(CrowdData.EMITTERS.size() == 1, "JSON round-trip count");
        check("A2".equals(SoundDeviceData.nodeLabel(CrowdData.EMITTERS.get(0))), "JSON round-trip preserves A2 label");

        // 10. A1, A2, A3 / B1, B2 sequential auto-numbering + reusing freed index A2 when removed
        List<CrowdData.Emitter> world = new ArrayList<>();
        CrowdData.Emitter a1 = SoundDeviceData.create("minecraft:overworld", 0, 64, 0, SoundDeviceData.MOUNT_FLOOR);
        world.add(a1);
        SoundDeviceData.assignChannelAndNumber(world, a1, "a", true); // lower-case 'a' normalizes to 'A'
        check("A".equals(a1.soundChannel) && SoundDeviceData.nodeIndex(a1) == 1 && "A1".equals(SoundDeviceData.nodeLabel(a1)),
                "First node on channel a -> A1");
        SoundDeviceData.applyPreset(a1, "market");
        a1.soundChannel = "A";
        a1.soundRadius = 36.0;

        CrowdData.Emitter a2 = SoundDeviceData.create("minecraft:overworld", 12, 64, 0, SoundDeviceData.MOUNT_CEILING);
        world.add(a2);
        SoundDeviceData.assignChannelAndNumber(world, a2, "A", true);
        check("A2".equals(SoundDeviceData.nodeLabel(a2)), "Second node on A -> A2");

        CrowdData.Emitter a3 = SoundDeviceData.create("minecraft:overworld", 24, 64, 0, SoundDeviceData.MOUNT_NORTH);
        world.add(a3);
        SoundDeviceData.assignChannelAndNumber(world, a3, "A", true);
        check("A3".equals(SoundDeviceData.nodeLabel(a3)), "Third node on A -> A3");

        CrowdData.Emitter b1 = SoundDeviceData.create("minecraft:overworld", 50, 64, 0, SoundDeviceData.MOUNT_FLOOR);
        world.add(b1);
        SoundDeviceData.assignChannelAndNumber(world, b1, "B", true);
        check("B1".equals(SoundDeviceData.nodeLabel(b1)), "First node on B -> B1");
        SoundDeviceData.applyPreset(b1, "tavern");
        b1.soundChannel = "B";

        // Remove A2 and place a new lantern on Channel A -> must cleanly reclaim freed slot A2!
        world.remove(a2);
        CrowdData.Emitter a2Reclaimed = SoundDeviceData.create("minecraft:overworld", 14, 65, 2, SoundDeviceData.MOUNT_EAST);
        world.add(a2Reclaimed);
        SoundDeviceData.assignChannelAndNumber(world, a2Reclaimed, "A", true);
        check("A2".equals(SoundDeviceData.nodeLabel(a2Reclaimed)), "New A node must reuse freed index A2");

        // 11. Template inheritance preserves new node's physical mount & coordinates while copying A1's acoustic profile
        check("builtin:ambient/market_square.ogg".equals(a2Reclaimed.soundId), "A2 must inherit A1 main track");
        check("builtin:ambient/night_town.ogg".equals(a2Reclaimed.soundNightId), "A2 must inherit A1 night track");
        check(a2Reclaimed.soundEvents != null && a2Reclaimed.soundEvents.size() == 3, "A2 must inherit A1 sprinkle pool");
        approx(SoundDeviceData.radius(a2Reclaimed), 36.0, 1e-6, "A2 must inherit A1 radius");
        check(SoundDeviceData.MOUNT_EAST.equals(a2Reclaimed.soundMount), "A2 must keep its own EAST wall mount");

        // 12. syncChannelPeers propagates edits across A1/A2/A3 without touching B1 or overwriting node mounts/indices
        a1.soundVolume = 0.62;
        a1.soundPitch = 1.15;
        a1.soundSchedule = SoundDeviceData.SCHED_DUSK;
        int synced = SoundDeviceData.syncChannelPeers(world, a1, false);
        check(synced == 2, "syncChannelPeers should update exactly 2 peers (A2 and A3)");
        approx(SoundDeviceData.baseVolume(a3), 0.62, 1e-6, "A3 synced volume");
        approx(SoundDeviceData.basePitch(a2Reclaimed), 1.15, 1e-6, "A2 synced pitch");
        check(SoundDeviceData.SCHED_DUSK.equals(SoundDeviceData.schedule(a3)), "A3 synced schedule");
        check(SoundDeviceData.MOUNT_NORTH.equals(a3.soundMount), "syncChannelPeers must preserve A3 mount");
        check(SoundDeviceData.nodeIndex(a3) == 3, "syncChannelPeers must preserve A3 node index");
        check("builtin:ambient/medieval_tavern.ogg".equals(b1.soundId), "Channel B must remain untouched by Channel A sync");

        // 13. Channel member sorting (A1 < A2 < A3) and cross-dimension isolation
        CrowdData.Emitter netherA1 = SoundDeviceData.create("minecraft:the_nether", 0, 64, 0, SoundDeviceData.MOUNT_FLOOR);
        world.add(netherA1);
        SoundDeviceData.assignChannelAndNumber(world, netherA1, "A", true);
        check("A1".equals(SoundDeviceData.nodeLabel(netherA1)), "Other dimension starts its own A1");
        check(netherA1.soundId.isEmpty(), "Other dimension must NOT inherit Overworld A1 tracks");

        List<CrowdData.Emitter> overworldA = SoundDeviceData.channelMembers(world, "minecraft:overworld", "A");
        check(overworldA.size() == 3, "Overworld A should have 3 members");
        check("A1".equals(SoundDeviceData.nodeLabel(overworldA.get(0)))
                && "A2".equals(SoundDeviceData.nodeLabel(overworldA.get(1)))
                && "A3".equals(SoundDeviceData.nodeLabel(overworldA.get(2))),
                "channelMembers must sort ascending A1, A2, A3");

        // 14. Standard A..H distinct color palette + boundary validation on invalid soundNodeIndex
        Set<Integer> colors = new HashSet<>();
        for (String ch : SoundDeviceData.STANDARD_CHANNELS) {
            check(SoundDeviceData.isStandardChannel(ch), ch + " must be standard channel");
            colors.add(SoundDeviceData.channelColor(ch));
        }
        check(colors.size() == 8, "All 8 standard channels A..H must have distinct colors");

        CrowdData.Emitter badIdx = SoundDeviceData.create("minecraft:overworld", 9, 64, 9, SoundDeviceData.MOUNT_FLOOR);
        badIdx.soundNodeIndex = 0;
        check(!SoundDeviceData.valid(badIdx), "soundNodeIndex=0 must be rejected by valid()");
        badIdx.soundNodeIndex = SoundDeviceData.MAX_NODE_INDEX + 1;
        check(!SoundDeviceData.valid(badIdx), "soundNodeIndex > MAX_NODE_INDEX must be rejected by valid()");
        SoundDeviceData.refresh(badIdx);
        check(badIdx.soundNodeIndex == null && SoundDeviceData.valid(badIdx), "refresh() must sanitize out-of-range node index");

        long ms = (System.nanoTime() - t0) / 1_000_000L;
        System.out.println("SOUND_V3_SELF_TEST_ALL_PASSED (100k ops + 14 test groups in " + ms + " ms)");
    }
}
