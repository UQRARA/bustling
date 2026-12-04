package dev.bustling;

import com.google.gson.Gson;
import java.util.HashSet;
import java.util.Set;

public final class CrowdSpeedAndObjectsRegression {
    private static final Gson JSON = new Gson();

    public static void main(String[] args) {
        speeds();
        duplicates();
        System.out.println("PASS speed ranges, legacy pace, repeated models and independent group references");
    }

    private static void speeds() {
        var row = JSON.fromJson("""
                {"id":"old-region","type":"region","speed":1.65}
                """, CrowdData.Emitter.class);
        require(CrowdSpeed.valid(row) && CrowdSpeed.lower(row) == 1.65 && CrowdSpeed.upper(row) == 1.65, "legacy range");
        double[] legacyVelocity = {1, 2};
        CrowdSpeed.applyPace(row, legacyVelocity, CrowdSpeed.pace(row, 0));
        require(legacyVelocity[0] == 1 && legacyVelocity[1] == 2, "legacy movement is retained");

        CrowdSpeed.setLower(row, .65);
        CrowdSpeed.setUpper(row, 2.4);
        var picked = new HashSet<Double>();
        for (int i = 0; i < 64; i++) {
            double speed = CrowdSpeed.pace(row, i);
            require(speed >= .65 && speed <= 2.4 && CrowdSpeed.pace(row, i) == speed, "stable individual pace");
            double[] v = {0, -1};
            CrowdSpeed.applyPace(row, v, speed);
            require(v[0] == 0 && v[1] == -speed, "movement uses pace without changing heading");
            picked.add(speed);
        }
        require(picked.size() == 64, "distinct paces");
        var snapshot = CrowdSettings.snapshot(row, Set.of(CrowdSettings.Field.SPEED));
        var loaded = JSON.fromJson(JSON.toJson(snapshot), CrowdData.Emitter.class);
        require(CrowdSpeed.lower(loaded) == .65 && CrowdSpeed.upper(loaded) == 2.4, "range survives clipboard and JSON");
        loaded.speedMin = 4d;
        require(!CrowdSpeed.valid(loaded), "reject inverted range");
        CrowdSpeed.setUpper(row, .4);
        require(CrowdSpeed.lower(row) == .4 && CrowdSpeed.upper(row) == .4, "upper change keeps bounds ordered");
        CrowdSpeed.setLower(row, 3.5);
        require(CrowdSpeed.valid(row) && CrowdSpeed.pace(row, 40) == 3.5, "lower change and fixed speed");
        CrowdSpeed.reset(row);
        require(!CrowdSpeed.ranged(row) && CrowdSpeed.pace(row, 10) == 1, "reset");
    }

    private static void duplicates() {
        var row = new CrowdData.Emitter("repeated-models", "region");
        row.appearance = "entity";
        var legacy = new CrowdData.Emitter.MobWeight("minecraft:villager", 1, "", "");
        row.mobs.add(legacy);
        var legacyKey = CrowdTeams.ObjectKey.of(legacy);
        require(legacyKey.equals(new CrowdTeams.ObjectKey(legacy.id, "")), "legacy team key");
        row.teams = CrowdTeams.create(CrowdTeams.of(row), Set.of(legacyKey));
        require(ObjectEntries.append(row, legacy.id, "", "Villager"), "repeated villager");
        require(ObjectEntries.append(row, "bustling:skin_pack/test", "", "Skin pack"), "skin pack");
        require(ObjectEntries.append(row, "bustling:skin_pack/test", "", "Skin pack"), "repeated skin pack");
        var newVillager = row.mobs.get(1);
        var skinA = row.mobs.get(2);
        var skinB = row.mobs.get(3);
        require(!ObjectEntries.key(skinA).equals(ObjectEntries.key(skinB)) && ObjectEntries.valid(row.mobs), "independent entries");
        var firstPackKey = CrowdTeams.ObjectKey.of(skinA);
        var secondPackKey = CrowdTeams.ObjectKey.of(skinB);
        row.teams = CrowdTeams.create(CrowdTeams.of(row), Set.of(firstPackKey));
        row.teams = CrowdTeams.create(CrowdTeams.of(row), Set.of(secondPackKey, CrowdTeams.ObjectKey.of(newVillager)));
        require(row.teams.size() == 3 && CrowdTeams.valid(row), "same appearance in separate teams");

        ObjectEntries.setMobWeightByKey(row, ObjectEntries.key(skinA), .72);
        require(skinA.weight == .72 && skinB.weight < .12, "only selected entry gets requested weight");
        var clone = CrowdSettings.snapshot(row);
        var restored = JSON.fromJson(JSON.toJson(clone), CrowdData.Emitter.class);
        require(restored.mobs.size() == 4 && CrowdTeams.valid(restored) && ObjectEntries.valid(restored.mobs), "save and reload duplicates");
        require(CrowdTeams.ObjectKey.of(restored.mobs.getFirst()).equals(legacyKey)
                && CrowdTeams.ObjectKey.of(restored.mobs.getLast()).equals(secondPackKey), "clipboard and save keep team references");
        ObjectEntries.removeMob(restored, "bustling:skin_pack/test");
        require(restored.mobs.size() == 3 && CrowdTeams.of(restored).stream().anyMatch(t -> t.objects().contains(firstPackKey))
                && CrowdTeams.of(restored).stream().noneMatch(t -> t.objects().contains(secondPackKey)), "remove just one duplicate and its membership");
        restored.mobs.get(1).entryId = restored.mobs.get(2).entryId;
        require(!ObjectEntries.valid(restored.mobs), "reject repeated identifiers");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
