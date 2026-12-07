package dev.bustling;

import com.google.gson.Gson;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public final class CrowdEquipmentRegression {
    private static final CrowdLoadouts.Slot MAIN = CrowdLoadouts.Slot.MAINHAND;
    private static final CrowdLoadouts.Slot OFF = CrowdLoadouts.Slot.OFFHAND;

    public static void main(String[] args) {
        var row = CrowdLoadouts.setItem(List.of(), 0, "minecraft:iron_sword");
        check(row.getFirst().percent() == 20 && emptyChance(row) == 80, "a new item shares the row with four empty cells");
        row = CrowdLoadouts.setItem(row, 3, "minecraft:golden_sword");
        check(emptyChance(row) == 60, "adding a second item takes over its cell's chance");
        row = CrowdLoadouts.setPercent(row, 3, 70);
        check(row.get(0).percent() == 8 && row.get(1).percent() == 8 && row.get(3).percent() == 70,
                "changing an item rebalances the other item and empty cells together");
        row = CrowdLoadouts.setPercent(row, 3, 100);
        row = CrowdLoadouts.setPercent(row, 3, 0);
        check(row.get(0).percent() == 25 && row.get(1).percent() == 25, "all-zero siblings can regain a share");
        row = CrowdLoadouts.setItem(row, 4, "minecraft:golden_sword");
        check(row.get(3).empty() && row.get(3).percent() == 25 && row.get(4).percent() == 0,
                "duplicate swaps preserve the item and empty weights");
        var cleared = CrowdLoadouts.setItem(row, 0, CrowdLoadouts.EMPTY);
        check(emptyChance(cleared) == 100 && cleared.get(0).percent() == 25,
                "clearing a cell gives its previous chance to unequipped");
        var legacy = Arrays.asList(new CrowdLoadouts.Choice("minecraft:iron_sword", 100), null, null, null, null);
        check(CrowdLoadouts.valid(CrowdLoadouts.withRow(null, MAIN, legacy))
                && CrowdLoadouts.cell(legacy, 1).percent() == 0 && emptyChance(CrowdLoadouts.setPercent(legacy, 1, 35)) == 35,
                "legacy empty cells are editable without altering the old row until an edit");
        check(CrowdLoadouts.setItem(legacy, 1, "minecraft:stone_sword").get(1).percent() == 20,
                "new gear in a previously unused cell receives a starting chance");

        var off = CrowdLoadouts.setItem(List.of(), 0, "minecraft:shield");
        var profile = CrowdLoadouts.withRow(CrowdLoadouts.withRow(null, MAIN, row), OFF, off);
        var json = new Gson().toJson(profile);
        check(CrowdLoadouts.valid(profile) && new Gson().fromJson(json, CrowdLoadouts.Profile.class).equals(profile),
                "multiple weighted empty cells survive validation and JSON round trip");
        check(CrowdLoadouts.row(profile, OFF).equals(off), "editing the main hand leaves the offhand untouched");
        int unequipped = 0, armed = 0;
        for (int i = 0; i < 1_000; i++) {
            var pick = CrowdLoadouts.pick(row, "lane", i, MAIN);
            if (pick.empty()) unequipped++;
            else if (pick.item().equals("minecraft:iron_sword")) armed++;
        }
        check(unequipped > 690 && unequipped < 810 && unequipped + armed == 1_000,
                "the roll selects empty weights, with no chance for a zero-weight item");
        check(CrowdLoadouts.pick(cleared, "lane", 11, MAIN).empty(), "a fully empty configured row returns an explicit empty slot");
        var malformed = new CrowdLoadouts.Profile(List.of());
        check(!CrowdLoadouts.valid(malformed), "reject incomplete profiles");
        var firstGun = new CrowdLoadouts.Gun("tacz:ak47", "town:patrol",
                Map.of("SCOPE", new CrowdLoadouts.Attachment("tacz:sight_sro_dot", "tacz:sight_sro_dot_blue")));
        var secondGun = new CrowdLoadouts.Gun("tacz:glock_17", null, null);
        var weapons = CrowdLoadouts.setItem(List.of(), 0, "tacz:modern_kinetic_gun", firstGun);
        weapons = CrowdLoadouts.setItem(weapons, 1, "tacz:modern_kinetic_gun", secondGun);
        weapons = CrowdLoadouts.setPercent(weapons, 0, 65);
        var gunProfile = CrowdLoadouts.withRow(null, MAIN, weapons);
        check(CrowdLoadouts.valid(gunProfile) && new Gson().fromJson(new Gson().toJson(gunProfile),
                CrowdLoadouts.Profile.class).equals(gunProfile), "gun variants and attachment IDs survive JSON and weight edits");
        check(weapons.getFirst().gun().equals(firstGun) && weapons.get(1).gun().equals(secondGun),
                "same TaCZ registry item supports distinct appearance records");
        var wrong = new CrowdLoadouts.Gun("tacz:ak47", null, Map.of("other", new CrowdLoadouts.Attachment("tacz:default", null)));
        check(!CrowdLoadouts.valid(CrowdLoadouts.withRow(null, MAIN,
                CrowdLoadouts.setItem(List.of(), 0, "tacz:modern_kinetic_gun", wrong))), "unknown attachment categories are rejected");
        var source = new CrowdData.Emitter("lane", "line");
        source.appearance = "entity";
        source.mobs = List.of(new CrowdData.Emitter.MobWeight("minecraft:zombie", 1, null, null));
        var group = new CrowdTeams.Team(CrowdTeams.Mode.COLUMN, List.of(new CrowdTeams.ObjectKey("minecraft:zombie", "")));
        source.teams = List.of(group.withEquipment(profile));
        source.equipment = CrowdLoadouts.withRow(null, OFF, off);
        check(CrowdRoster.equipment(source, 0).equals(profile), "actor uses its group profile");
        check(CrowdRoster.equipment(source, 100) == null, "unassigned actor can use layout defaults");
        check(source.teams.getFirst().withPopulation(2, 4).withMode(CrowdTeams.Mode.WANDER).equipment().equals(profile),
                "formation edits preserve equipment");
        var target = CrowdSettings.snapshot(source);
        check(target.equipment.equals(source.equipment) && target.teams.getFirst().equipment().equals(profile),
                "object clipboard preserves both profiles");

        var horse = new CrowdTeams.Mount("minecraft:horse", null, null, 0.15);
        check(horse.valid(), "valid horse mount passes");
        var gearedHorse = horse.withSaddle(true).withArmor("minecraft:diamond_horse_armor", null);
        var gearedLlama = new CrowdTeams.Mount("minecraft:llama").withArmor("minecraft:red_carpet", null).withChest(true);
        var dyedHorse = new CrowdTeams.Mount("minecraft:horse").withArmor("minecraft:leather_horse_armor", 0x3366cc);
        check(gearedHorse.valid() && gearedLlama.valid() && dyedHorse.valid(), "geared mounts validate cleanly");
        check(!new CrowdTeams.Mount("minecraft:horse").withArmor("bad item!", null).valid(), "invalid armor id rejected");
        check(!new CrowdTeams.Mount("minecraft:horse").withArmor("minecraft:leather_horse_armor", -1).valid(), "invalid armor color rejected");
        check(gearedHorse.equals(new Gson().fromJson(new Gson().toJson(gearedHorse), CrowdTeams.Mount.class)),
                "mount gear survives Gson JSON round-trip");
        check(gearedLlama.equals(new Gson().fromJson(new Gson().toJson(gearedLlama), CrowdTeams.Mount.class)),
                "llama carpet and chest survive Gson JSON round-trip");
        check(!new CrowdTeams.Mount("", null, null, null).valid(), "blank mount id rejected");
        check(!new CrowdTeams.Mount("minecraft:horse", null, null, 12.0).valid(), "out-of-bounds offset rejected");
        var mountedGroup = group.withMount(horse);
        source.teams = List.of(mountedGroup);
        check(horse.equals(CrowdRoster.mount(source, 0)), "actor uses its group mount");
        check(CrowdRoster.mount(source, 100) == null, "unassigned actor has no mount");
        check(horse.equals(mountedGroup.withPopulation(2, 4).withMode(CrowdTeams.Mode.WANDER).withId("cavalry").mount()),
                "group edits preserve mount");
        var createdMounted = CrowdTeams.create(List.of(), java.util.Set.of(new CrowdTeams.ObjectKey("minecraft:zombie", "")), horse);
        check(CrowdTeams.valid(createdMounted) && horse.equals(createdMounted.getFirst().mount()),
                "create with mount attaches mount cleanly");
        check(horse.equals(new Gson().fromJson(new Gson().toJson(mountedGroup), CrowdTeams.Team.class).mount()),
                "mount survives Gson JSON round-trip");
        var copiedMount = CrowdSettings.snapshot(source);
        check(horse.equals(copiedMount.teams.getFirst().mount()), "object clipboard preserves group mount");
        var spacedGroup = mountedGroup.withSpacing(1.85);
        check(spacedGroup.spacing() != null && Math.abs(spacedGroup.spacing() - 1.85) < 1e-6,
                "group spacing stores normalized spacing");
        check(CrowdTeams.valid(List.of(spacedGroup)), "validates group spacing within range");
        check(Math.abs(CrowdTeams.gapFor(0.9, null, 0.3) - CrowdTeams.gap(0.9, 0.3)) < 1e-6,
                "null group spacing falls back to layout default gap");
        check(CrowdTeams.gapFor(0.9, 2.2, 0.3) > CrowdTeams.gap(0.9, 0.3),
                "custom group spacing expands formation gap");
        check(!CrowdTeams.valid(List.of(new CrowdTeams.Team(CrowdTeams.Mode.COLUMN, 0,
                List.of(new CrowdTeams.ObjectKey("minecraft:zombie", "")), 1, null, null, null, null, null, null, 9.9))),
                "rejects out-of-range group spacing");
        check(Math.abs(new Gson().fromJson(new Gson().toJson(spacedGroup), CrowdTeams.Team.class).spacing() - 1.85) < 1e-6,
                "group spacing survives Gson JSON round-trip");

        // Verify unlocked wedge size and CrowdTeams.addObjects drag-to-group.
        var customWedge = spacedGroup.withMode(CrowdTeams.Mode.WEDGE).withPopulation(1, 9);
        check(customWedge.sizePerCopy() == 9 && CrowdTeams.valid(List.of(customWedge)),
                "wedge formation supports unlocked custom member count");
        var extraObj = new CrowdTeams.ObjectKey("minecraft:husk", "");
        var addedGroups = CrowdTeams.addObjects(List.of(customWedge), customWedge, java.util.Set.of(extraObj));
        check(addedGroups.size() == 1 && addedGroups.getFirst().objects().size() == 2
                && addedGroups.getFirst().objects().contains(extraObj),
                "addObjects merges outside entities into existing group cleanly");

        // Verify CrowdSizes L/M/S presets and proportional scale.
        var mobRow = new CrowdData.Emitter.MobWeight("minecraft:villager", 1.0, "", "Villager");
        mobRow.entryId = java.util.UUID.randomUUID().toString();
        source.appearance = "entity";
        source.teams = null;
        source.mobs = new java.util.ArrayList<>(List.of(mobRow));
        WorldSystem.invalidate();
        var ghost = new CrowdSampler.Ghost(0, 64, 0, 0, .35f, 1.875f, 0xffffff, 0, 0, 0);
        check(CrowdSizes.get(source, mobRow) == CrowdSizes.Tier.MEDIUM
                && Math.abs(CrowdSizes.renderedSize(ghost, source) - 1.875f) < 1e-4,
                "entities default to Medium standard Steve size");
        CrowdSizes.set(source, mobRow, CrowdSizes.Tier.LARGE);
        check(Math.abs(CrowdSizes.renderedSize(ghost, source) - 2.5f) < 1e-4 && CrowdEdits.valid(source)
                && CrowdSizes.isLarge(source, 0) && CrowdSizes.paceMultiplier(source, 0) < 0.8
                && CrowdSizes.gaitMultiplier(source, 0) < 0.8,
                "Large entity size scales proportionally to ~2.5 blocks and uses heavy slow pace");
        CrowdSizes.set(source, mobRow, CrowdSizes.Tier.SMALL);
        check(Math.abs(CrowdSizes.renderedSize(ghost, source) - 1.5f) < 1e-4 && CrowdSizes.isSmall(source, 0)
                && CrowdSizes.paceMultiplier(source, 0) == 1.0 && CrowdSizes.gaitMultiplier(source, 0) > 1.1,
                "Small entity size scales proportionally to ~1.5 blocks with lively gait");
        source.mobs.clear();
        CrowdSizes.prune(source);
        check(source.objectSizes == null, "pruning removed entity clears stale size tag");

        System.out.println("PASS equipment distributions, deterministic sampling, group settings, mounts, spacing, unlocked wedge, addObjects and L/M/S sizes");
    }

    private static int emptyChance(List<CrowdLoadouts.Choice> row) {
        return row.stream().filter(CrowdLoadouts.Choice::empty).mapToInt(CrowdLoadouts.Choice::percent).sum();
    }

    private static void check(boolean ok, String failure) {
        if (!ok) throw new AssertionError(failure);
    }
}
