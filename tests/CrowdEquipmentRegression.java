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
        System.out.println("PASS equipment distributions, deterministic sampling, group settings, JSON and object clipboard");
    }

    private static int emptyChance(List<CrowdLoadouts.Choice> row) {
        return row.stream().filter(CrowdLoadouts.Choice::empty).mapToInt(CrowdLoadouts.Choice::percent).sum();
    }

    private static void check(boolean ok, String failure) {
        if (!ok) throw new AssertionError(failure);
    }
}
