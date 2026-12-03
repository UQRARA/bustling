package dev.bustling;

import com.google.gson.Gson;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.LinkedHashSet;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

public final class CrowdStorageRegression {
    private static final Gson GSON = new Gson();

    public static void main(String[] args) throws Exception {
        ServerPlayer editor = new ServerPlayer();
        ServerLifecycleHooks.currentServer = editor.server;
        Path config = Path.of(System.getProperty("bustling.qa.config"));
        Path legacy = config.resolve("bustling/server/qa-world/data.json");
        Files.createDirectories(legacy.getParent());
        var street = new CrowdData.Emitter("street", "region");
        var square = new CrowdData.Emitter("square", "region");
        street.density = square.density = 10;
        write(legacy, street, square);

        useWorld(config.resolve("world-a"));
        Path worldA = ServerCrowdStore.file();
        check(Files.isRegularFile(worldA) && Files.isRegularFile(legacy)
                && Files.isRegularFile(legacy.resolveSibling("data.json.migrated")), "migrates to the world and keeps the original");
        var streetEdit = density(street, 11);
        var squareEdit = density(square, 12);
        send(editor, 1, edit(street, streetEdit));
        send(new ServerPlayer(), 1, edit(square, squareEdit));
        check(BustlingNet.accepted && stored("street").density == 11 && stored("square").density == 12,
                "two players' independent edits are merged");
        send(new ServerPlayer(), 2, edit(street, density(street, 17)));
        check(!BustlingNet.accepted && stored("street").density == 11, "same-record stale edits are rejected");
        send(editor, 3, edit(squareEdit, density(squareEdit, 20)), edit(street, null));
        check(!BustlingNet.accepted && stored("square").density == 12, "rejected batch applies none of its edits");

        editor.abilities.mayBuild = false;
        send(editor, 4, edit(streetEdit, null));
        check(!BustlingNet.accepted && stored("street") != null, "build permissions also apply to deletes");
        editor.abilities.mayBuild = true;
        ServerCrowdStore.handleClientEdit("{\"emitters\":[]}", editor);
        check(stored("street") != null, "a legacy overwrite cannot erase server data");

        ClientCrowdStore.applyJson(ServerCrowdStore.networkJson(0));
        clientLayout("street").density = 13;
        ClientCrowdStore.save();
        String sentFirst = PacketDistributor.sent.getLast();
        clientLayout("street").density = 14;
        ClientCrowdStore.save();
        String sentSecond = PacketDistributor.sent.getLast();
        var operation = GSON.fromJson(sentFirst, CrowdEdits.Request.class);
        check(operation.changes().size() == 1 && operation.changes().getFirst().key().id().equals("street"),
                "only edited layout is sent");
        ServerCrowdStore.handleClientEdit(sentFirst, editor);
        ClientCrowdStore.applyJson(ServerCrowdStore.networkJson(1, true));
        check(clientLayout("street").density == 14, "first reply preserves the second pending edit");
        ServerCrowdStore.handleClientEdit(sentSecond, editor);
        ClientCrowdStore.applyJson(ServerCrowdStore.networkJson(2, true));
        check(stored("street").density == 14, "both same-client edits are committed in order");

        Path journal = ServerCrowdStore.journal(worldA);
        check(Files.size(journal) > 0 && !Files.readString(worldA).contains("\"density\":14"),
                "edits append to the journal without rewriting the checkpoint");
        Files.write(journal, new byte[]{0, 0, 0}, java.nio.file.StandardOpenOption.APPEND);
        long interrupted = Files.size(journal);
        ServerCrowdStore.load();
        check(stored("street").density == 14 && Files.size(journal) == interrupted - 3,
                "reload replays acknowledged edits and trims an interrupted final write");

        useWorld(config.resolve("world-b"));
        check(stored("street") == null && !worldA.equals(ServerCrowdStore.file()),
                "another world with the same old key is independently initialized");
        Path worldB = ServerCrowdStore.file();
        Files.writeString(worldB, "{");
        ServerCrowdStore.load();
        ServerCrowdStore.save();
        check(!ServerCrowdStore.writable() && Files.readString(worldB).equals("{"), "bad saves are preserved");
        useWorld(config.resolve("world-a"));
        check(ServerCrowdStore.writable() && stored("street").density == 14, "returning to a valid world restores access");
        ServerCrowdStore.save();
        check(Files.notExists(journal) && Files.readString(worldA).contains("\"density\":14"),
                "checkpoint merges the journal into the world file");

        var point = InfoPoints.create("minecraft:overworld", new Vec3(2.5, 64, 6.5));
        point.pointType = "aversion";
        point.pointWeight = .8;
        point.pointRadius = 12d;
        send(editor, 20, new CrowdEdits.Change(CrowdEdits.key(point), null, CrowdEdits.value(point)));
        check(BustlingNet.accepted && InfoPoints.valid(stored(point.id)), "point placement is saved as layout metadata");
        var bad = GSON.fromJson(GSON.toJsonTree(point), CrowdData.Emitter.class);
        bad.pointRadius = 65d;
        send(editor, 21, edit(point, bad));
        check(!BustlingNet.accepted && InfoPoints.radius(stored(point.id)) == 12, "invalid point settings are rejected");
        ServerCrowdStore.load();
        ClientCrowdStore.applyJson(ServerCrowdStore.networkJson(0));
        var synced = clientLayout(point.id);
        check(InfoPoints.type(synced) == InfoPoints.Type.AVERSION && InfoPoints.weight(synced) == .8
                && synced.count == 0 && synced.a[0] == 2.5, "points survive journal reload and synchronize without adding actors");
        for (var type : List.of(InfoPoints.Type.INTEREST, InfoPoints.Type.GUIDE)) {
            var current = stored(point.id);
            var edited = GSON.fromJson(GSON.toJsonTree(current), CrowdData.Emitter.class);
            edited.pointType = type.key();
            if (type == InfoPoints.Type.INTEREST) edited.pointStay = 30;
            send(editor, 22 + type.ordinal(), edit(current, edited));
            check(BustlingNet.accepted, "server accepts " + type.key() + " points");
            ServerCrowdStore.load();
            ClientCrowdStore.applyJson(ServerCrowdStore.networkJson(0));
            check(InfoPoints.type(clientLayout(point.id)) == type, "point type survives save and synchronization");
            if (type == InfoPoints.Type.INTEREST) check(InfoPoints.stay(clientLayout(point.id)) == 30, "interest duration synchronizes");
        }
        var savedStreet = stored("street");
        var grouped = GSON.fromJson(GSON.toJsonTree(savedStreet), CrowdData.Emitter.class);
        var plain = CrowdTeams.ObjectKey.of(new CrowdData.Emitter.MobWeight("minecraft:villager", .3, null, "Villager"));
        var variant = CrowdTeams.ObjectKey.of(new CrowdData.Emitter.MobWeight("minecraft:villager", .3, "{variant:1}", "Villager"));
        var sameVariant = CrowdTeams.ObjectKey.of(new CrowdData.Emitter.MobWeight("minecraft:villager", .7, "{variant:1}", "Renamed"));
        check(!plain.equals(variant) && variant.equals(sameVariant), "group identity follows the object and its variant, independent of name and weight");
        var both = new LinkedHashSet<>(List.of(plain, variant));
        grouped.teams = CrowdTeams.create(List.of(new CrowdTeams.Team(CrowdTeams.Mode.DOUBLE_COLUMN, 8)), both);
        var defaultGroup = grouped.teams.getLast().withMode(CrowdTeams.Mode.WEDGE);
        check(CrowdTeams.numberOf(grouped.teams, defaultGroup) == 1 && defaultGroup.id() == null,
                "new object groups carry a stable number and a localized default ID");
        var movingGroup = defaultGroup.withId("Market Patrol");
        check(defaultGroup.movement().equals(movingGroup.movement()), "renaming does not change the navigation roster");
        grouped.teams = List.of(grouped.teams.getFirst(), movingGroup);
        send(editor, 31, edit(savedStreet, grouped));
        check(BustlingNet.accepted, "normal layout edits can save crowd groups");
        ServerCrowdStore.load();
        ClientCrowdStore.applyJson(ServerCrowdStore.networkJson(0));
        check(clientLayout("street").teams.equals(grouped.teams), "legacy quotas, object membership and custom group IDs survive synchronization");
        var split = CrowdTeams.create(grouped.teams, java.util.Set.of(variant));
        check(split.get(1).mode() == CrowdTeams.Mode.WEDGE && split.get(1).objects().equals(List.of(plain))
                && split.get(1).id().equals("Market Patrol") && split.get(1).number() == movingGroup.number()
                && split.get(2).mode() == CrowdTeams.Mode.WANDER && split.get(2).objects().equals(List.of(variant)),
                "regrouping detaches the selected object and preserves the old group's movement for its other objects");
        check(!CrowdTeams.valid(List.of(split.get(1), split.get(2).withId("market patrol"))), "group IDs are unique without case distinctions");
        check(!CrowdTeams.valid(List.of(split.get(1).withId("组 2"), split.get(2))), "a custom group ID cannot shadow another default ID");
        check(CrowdTeams.detach(split, both).equals(List.of(grouped.teams.getFirst())), "removing all objects drops empty groups");
        grouped.teams = split;
        CrowdTeams.removeObjectType(grouped, "minecraft:villager");
        check(grouped.teams.equals(List.of(split.getFirst())), "picker removal clears the old object type and its variants from all groups");
        grouped.teams = List.of(movingGroup, new CrowdTeams.Team(CrowdTeams.Mode.COLUMN, List.of(variant)));
        check(!CrowdEdits.valid(grouped), "an object cannot be assigned to two groups");
        grouped.teams = List.of(new CrowdTeams.Team(CrowdTeams.Mode.COLUMN, CrowdTeams.MAX_MEMBERS + 1));
        check(!CrowdEdits.valid(grouped), "group size is checked on the server");
        LayoutFilter.load("PATH,DEVICE");
        check(!LayoutFilter.shows(LayoutFilter.Kind.PATH) && LayoutFilter.shows(LayoutFilter.Kind.POINT)
                && LayoutFilter.hidden().equals("PATH,DEVICE"), "editing filters can be configured independently");

        WorldSystem.avoidBlocks = WorldSystem.avoidPlayers = false;
        WorldSystem.playerRadius = -7;
        WorldSystem.resetDefaults();
        check(WorldSystem.avoidBlocks && WorldSystem.avoidPlayers && WorldSystem.playerRadius == 6,
                "reset restores all avoidance settings");
        System.out.println("PASS per-world migration, corrupt save protection, independent edits, conflicts, acknowledgement and reset");
    }

    private static CrowdData.Emitter clientLayout(String id) {
        return CrowdData.EMITTERS.stream().filter(row -> row.id.equals(id)).findFirst().orElseThrow();
    }

    private static void useWorld(Path path) {
        System.setProperty("bustling.qa.world", path.toString());
        ServerCrowdStore.load();
    }

    private static void write(Path path, CrowdData.Emitter... emitters) throws Exception {
        var root = new CrowdData.Root();
        root.emitters = List.of(emitters);
        Files.writeString(path, GSON.toJson(root));
    }

    private static CrowdData.Emitter stored(String id) {
        return GSON.fromJson(ServerCrowdStore.toJson(), CrowdData.Root.class).emitters.stream()
                .filter(row -> id.equals(row.id)).findFirst().orElse(null);
    }

    private static CrowdData.Emitter density(CrowdData.Emitter before, int density) {
        var after = GSON.fromJson(GSON.toJsonTree(before), CrowdData.Emitter.class);
        after.density = density;
        return after;
    }

    private static CrowdEdits.Change edit(CrowdData.Emitter before, CrowdData.Emitter after) {
        return new CrowdEdits.Change(CrowdEdits.key(before), CrowdEdits.value(before), CrowdEdits.value(after));
    }

    private static void send(ServerPlayer player, long sequence, CrowdEdits.Change... changes) {
        ServerCrowdStore.handleClientEdit(GSON.toJson(new CrowdEdits.Request(sequence, List.of(changes))), player);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
