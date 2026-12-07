package dev.bustling;

import com.google.gson.Gson;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

public final class CopySettingsRegression {
    private static final String DIM = "minecraft:overworld";

    public static void main(String[] args) {
        var strip = new CrowdData.Emitter("strip", "line");
        strip.dim = DIM;
        strip.path = List.of(new double[] {0, 64, 0}, new double[] {16, 64, 0});
        strip.width = 7;
        strip.density = 39;
        strip.stepHeight = 1.5;
        strip.groundMode = 1;
        strip.groundBlocks = new ArrayList<>(List.of("minecraft:stone"));
        strip.appearance = "entity";
        var villagerMob = new CrowdData.Emitter.MobWeight("minecraft:villager", .65, "{Age:0}", "Resident");
        strip.mobs.add(villagerMob);
        CrowdSizes.set(strip, villagerMob, CrowdSizes.Tier.SMALL);
        strip.equipment = CrowdLoadouts.withRow(null, CrowdLoadouts.Slot.HEAD,
                CrowdLoadouts.setItem(List.of(), 0, "minecraft:iron_helmet"));
        strip.teams = List.of(new CrowdTeams.Team(CrowdTeams.Mode.COLUMN,
                List.of(CrowdTeams.ObjectKey.of(strip.mobs.getFirst()))).withSpacing(1.6));
        strip.speed = 2;
        strip.size = 2.25;
        strip.spacing = 1.2;

        var template = CrowdSettings.snapshot(strip);
        strip.mobs.getFirst().weight = .1;
        strip.groundBlocks.clear();

        ServerCrowdStore.load();
        ServerCrowdStore.placeDiffuser(DIM, 3, 63, 7);
        var device = DiffuserData.create(DIM, 3, 63, 7);
        double[] center = device.a;
        device.diffuserRadius = 11;
        device.diffuserLimit = 32;
        device.diffuserDecay = 2;
        device.enabled = false;
        device.redstoneControlled = true;
        CrowdSettings.paste(device, template);
        checkShared(device);
        check(device.teams.equals(strip.teams), "copying the model list carries its groups");
        check(device.width == 3 && device.diffuserRadius == 11 && device.diffuserLimit == 32
                && device.diffuserDecay == 2, "extra strip settings do not replace diffuser controls");
        check(device.a == center && !device.enabled && device.redstoneControlled, "device placement and power remain intact");
        check(device.count == 32, "actual population uses the target's radius and cap");

        var gson = new Gson();
        var previous = gson.fromJson(ServerCrowdStore.toJson(), CrowdData.Root.class).emitters.getFirst();
        var change = new CrowdEdits.Change(CrowdEdits.key(device), CrowdEdits.value(previous), CrowdEdits.value(device));
        ServerCrowdStore.handleClientEdit(gson.toJson(new CrowdEdits.Request(1, List.of(change))),
                new net.minecraft.server.level.ServerPlayer());
        var saved = gson.fromJson(ServerCrowdStore.toJson(), CrowdData.Root.class).emitters.getFirst();
        checkShared(saved);
        check(DiffuserData.valid(saved) && saved.diffuserRadius == 11 && saved.diffuserDecay == 2,
                "server preserves device geometry and stores pasted settings");

        var wide = gson.fromJson(gson.toJsonTree(saved), CrowdData.Emitter.class);
        wide.diffuserRadius = 124;
        wide.teams = List.of(new CrowdTeams.Team(CrowdTeams.Mode.DIAMOND, 4));
        var widen = new CrowdEdits.Change(CrowdEdits.key(wide), CrowdEdits.value(saved), CrowdEdits.value(wide));
        ServerCrowdStore.handleClientEdit(gson.toJson(new CrowdEdits.Request(2, List.of(widen))),
                new net.minecraft.server.level.ServerPlayer());
        var widened = gson.fromJson(ServerCrowdStore.toJson(), CrowdData.Root.class).emitters.getFirst();
        check(widened.diffuserRadius == 124 && widened.count == saved.diffuserLimit,
                "server accepts the full diffuser radius and still enforces the population limit");
        check(wide.teams.equals(widened.teams), "device settings packets preserve the group layout");
        wide.diffuserRadius = 125;
        DiffuserData.refresh(wide);
        check(wide.diffuserRadius == 124, "diffusion radius clamps at 124");

        var other = DiffuserData.create(DIM, 9, 63, 7);
        CrowdSettings.paste(other, CrowdSettings.snapshot(device));
        checkShared(other);
        check(other.diffuserRadius == 11 && other.diffuserLimit == 32 && other.diffuserDecay == 2
                && DiffuserData.valid(other) && !other.id.equals(device.id), "diffuser profiles copy between different blocks");

        var area = new CrowdData.Emitter("area", "region");
        double[] corner = area.b;
        area.width = 5;
        CrowdSettings.paste(area, CrowdSettings.snapshot(device));
        checkShared(area);
        check(area.b == corner && area.width == 5 && area.enabled, "device data does not overwrite area geometry or activation");
        other.mobs.getFirst().weight = 1;
        other.groundBlocks.clear();
        checkShared(device);
        var selective = EnumSet.of(CrowdSettings.Field.DENSITY, CrowdSettings.Field.CLIMB, CrowdSettings.Field.WIDTH);
        var partial = CrowdSettings.snapshot(strip, selective);
        var receiving = DiffuserData.create(DIM, 8, 63, 8);
        receiving.speed = 5;
        receiving.width = 9;
        receiving.density = 11;
        receiving.teams = List.of(new CrowdTeams.Team(CrowdTeams.Mode.DOUBLE_COLUMN, 3));
        var receivingTeams = receiving.teams;
        selective.remove(CrowdSettings.Field.DENSITY);
        check(CrowdSettings.paste(receiving, partial, selective)
                && receiving.stepHeight == 1.5 && receiving.density == 11 && receiving.width == 9 && receiving.speed == 5
                && receiving.teams.equals(receivingTeams),
                "paste applies only compatible selected fields");
        check(!CrowdSettings.paste(receiving, partial, EnumSet.of(CrowdSettings.Field.WIDTH)),
                "incompatible fields never paste");

        var options = CrowdSettings.copyOptions();
        check(options.size() == 11 && !options.contains(CrowdSettings.Field.SIZE)
                && !options.contains(CrowdSettings.Field.OPACITY) && !options.contains(CrowdSettings.Field.AVOIDANCE)
                && !options.contains(CrowdSettings.Field.PLAYER) && !options.contains(CrowdSettings.Field.ENABLED)
                && !options.contains(CrowdSettings.Field.APPEARANCE)
                && options.contains(CrowdSettings.Field.GROUPS) && options.contains(CrowdSettings.Field.EQUIPMENT)
                && options.contains(CrowdSettings.Field.DEVICE),
                "clipboard only offers settings from the current editors");
        var all = EnumSet.allOf(CrowdSettings.Field.class);
        var stripOptions = CrowdSettings.clipboardFieldsFor(all, strip);
        var areaOptions = CrowdSettings.clipboardFieldsFor(all, area);
        var diffuserOptions = CrowdSettings.clipboardFieldsFor(all, device);
        check(stripOptions.size() == 9 && stripOptions.contains(CrowdSettings.Field.WIDTH)
                && stripOptions.contains(CrowdSettings.Field.GROUPS) && stripOptions.contains(CrowdSettings.Field.EQUIPMENT)
                && !stripOptions.contains(CrowdSettings.Field.REDSTONE), "path fields include width only for paths");
        check(areaOptions.size() == 8 && !areaOptions.contains(CrowdSettings.Field.WIDTH),
                "area fields do not include path width");
        check(diffuserOptions.size() == 10 && diffuserOptions.contains(CrowdSettings.Field.DEVICE)
                && diffuserOptions.contains(CrowdSettings.Field.REDSTONE)
                && !diffuserOptions.contains(CrowdSettings.Field.WIDTH), "only diffusers carry device settings");
        double sizeBefore = receiving.size;
        var clipboard = CrowdSettings.snapshot(strip, stripOptions);
        var partialCopy = EnumSet.copyOf(stripOptions);
        partialCopy.retainAll(diffuserOptions);
        check(CrowdSettings.paste(receiving, clipboard, partialCopy) && receiving.size == sizeBefore
                && receiving.density == strip.density && receiving.speed == strip.speed
                && strip.teams.equals(receiving.teams) && strip.equipment.equals(receiving.equipment),
                "clipboard copies groups, spacing, and equipment cleanly without hidden settings");

        // Selective MODELS copy does not clobber destination teams or equipment.
        var modelOnlyTarget = new CrowdData.Emitter("model-only", "region");
        modelOnlyTarget.teams = List.of(new CrowdTeams.Team(CrowdTeams.Mode.DIAMOND, 4));
        var customEquip = CrowdLoadouts.withRow(null, CrowdLoadouts.Slot.MAINHAND,
                CrowdLoadouts.setItem(List.of(), 0, "minecraft:iron_sword"));
        modelOnlyTarget.equipment = customEquip;
        check(CrowdSettings.paste(modelOnlyTarget, clipboard, EnumSet.of(CrowdSettings.Field.MODELS))
                && "entity".equals(modelOnlyTarget.appearance) && !modelOnlyTarget.mobs.isEmpty()
                && modelOnlyTarget.teams.size() == 1 && modelOnlyTarget.teams.getFirst().mode() == CrowdTeams.Mode.DIAMOND
                && customEquip.equals(modelOnlyTarget.equipment),
                "models copy leaves destination groups and equipment intact unless selected");

        System.out.println("PASS clipboard options, compatible settings, separate geometry, filtered snapshots, detached models and server sync");
    }

    private static void checkShared(CrowdData.Emitter emitter) {
        check(emitter.density == 39 && emitter.stepHeight == 1.5 && emitter.groundMode == 1
                && emitter.groundBlocks.equals(List.of("minecraft:stone")), "density, climbing and ground filter transfer");
        var row = emitter.mobs.getFirst();
        check(emitter.appearance.equals("entity") && row.id.equals("minecraft:villager")
                && row.weight == .65 && row.nbt.equals("{Age:0}") && row.name.equals("Resident"), "models transfer with metadata");
        check(emitter.speed == 2 && emitter.size == 2.25 && emitter.spacing == 1.2, "shared movement and model size transfer");
    }

    private static void check(boolean condition, String expected) {
        if (!condition) throw new AssertionError(expected);
    }
}
