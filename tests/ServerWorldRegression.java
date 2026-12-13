package dev.bustling;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/** Test-only subscriber added to a temporary JAR and run in a disposable dedicated world. */
@EventBusSubscriber(modid = "bustling")
public final class ServerWorldRegression {
    private static void require(boolean ok, String msg) {
        if (!ok) throw new AssertionError(msg);
    }

    private static boolean failed;

    @SubscribeEvent
    public static void check(ServerStartedEvent event) {
        var server = event.getServer();
        try {
            if (net.neoforged.fml.ModList.get().isLoaded("tacz")) {
                var api = Class.forName("com.tacz.guns.api.TimelessAPI");
                var all = (Iterable<?>)api.getMethod("getAllCommonGunIndex").invoke(null);
                int count = 0, splash = 0, burning = 0;
                for (Object item : all) {
                    Object index = ((java.util.Map.Entry<?,?>)item).getValue();
                    Object data = index.getClass().getMethod("getGunData").invoke(index);
                    var info = TaczProfile.read(data,0);
                    require(info.rpm() > 0 && info.capacity() > 0 && info.reloadTicks() > 0,"invalid TaCZ data");
                    if (info.splashRadius() > 0) splash++;
                    if (info.igniteTicks() > 0) burning++;
                    if (count == 0) {
                        // An isolated copy exercises the optional flag even with no such pack installed.
                        var json = new com.google.gson.Gson();
                        Object copy = json.fromJson(json.toJson(data), data.getClass());
                        Object bullet = copy.getClass().getMethod("getBulletData").invoke(copy);
                        var flag = bullet.getClass().getDeclaredField("ignite");
                        flag.setAccessible(true);
                        flag.set(bullet, flag.getType().getConstructor(boolean.class).newInstance(true));
                        var timer = bullet.getClass().getDeclaredField("igniteEntityTime");
                        timer.setAccessible(true);
                        timer.setInt(bullet, 37);
                        var test = TaczProfile.read(copy, 0);
                        require(test.igniteTicks()==37, "TaCZ ignition duration lost");
                        var dummy = net.minecraft.world.entity.EntityType.COW.create(server.overworld());
                        test.apply(dummy);
                        require(dummy.getRemainingFireTicks()==37, "effect not applied");
                        System.out.println("PASS TaCZ synthetic ignite");
                    }
                    count++;
                }
                require(count > 0,"no common gun indices");
                System.out.println("PASS TaCZ common profiles="+count+" splash="+splash+" ignite="+burning);
            }
            checkBudgets();
            System.out.println("PASS server budget caps and formation reservation");
        } catch (Throwable t) {
            failed = true;
            t.printStackTrace();
        }
        try {
            checkFirstScaleUpdate(server);
            System.out.println("PASS initial MSPT response and hysteresis");
        } catch (Throwable t) {
            failed = true;
            t.printStackTrace();
        }
        for (String scenario : List.of("placement", "behavior", "relief", "goals", "branches", "contact", "endpoint", "formation", "blocked", "lod", "modes", "influence", "road", "area", "roadFear", "areaFear", "roadSoft", "areaSoft", "roadDoor", "areaDoor", "points", "sleeping", "roadReturn", "areaReturn", "cover", "swing", "memory")) {
            try {
                var motion = new ServerMotionRegression(server.overworld());
                switch (scenario) {
                    case "road", "area", "roadFear", "areaFear", "roadSoft", "areaSoft", "roadDoor", "areaDoor" ->
                            motion.crossing(scenario.startsWith("area"),scenario.endsWith("Fear"),!scenario.endsWith("Soft"),scenario.endsWith("Door"));
                    case "placement" -> motion.placement();
                    case "behavior" -> motion.behavior();
                    case "relief" -> motion.relief();
                    case "goals" -> motion.regionGoals();
                    case "branches" -> motion.branches();
                    case "contact" -> motion.playerContact();
                    case "points" -> motion.points();
                    case "sleeping" -> motion.sleeping();
                    case "roadReturn","areaReturn" -> motion.excursion(scenario.startsWith("area"));
                    case "cover" -> motion.cover();
                    case "swing" -> motion.swingingDoor();
                    case "memory" -> motion.playerMemory();
                    case "endpoint" -> motion.endpoint();
                    case "formation" -> motion.formation();
                    case "blocked" -> motion.blocked();
                    case "lod" -> motion.lod();
                    case "modes" -> motion.modes();
                    case "influence" -> motion.influence();
                }
                System.out.println("PASS server movement " + scenario);
            } catch (Throwable t) {
                failed = true;
                t.printStackTrace();
            }
        }
        try {
            var overworld = server.overworld();
            var nether = server.getLevel(Level.NETHER);
            var pos = new BlockPos(5, 90, 5);
            for (var level : List.of(overworld, nether)) {
                level.getChunkAt(pos);
                level.setBlockAndUpdate(pos, Blocks.OAK_FENCE_GATE.defaultBlockState());
            }
            long now = overworld.getGameTime();
            require(CrowdDoors.tryOpenServer(overworld, now, pos), "open overworld");
            require(CrowdDoors.tryOpenServer(nether, now, pos), "open nether");
            require(open(overworld,pos) && open(nether,pos), "both dimensions must open independently");
            CrowdDoors.autoCloseServer(overworld, now + 61, p -> true);
            CrowdDoors.autoCloseServer(nether, now + 61, p -> false);
            require(open(overworld,pos) && !open(nether,pos), "occupancy must stay in its own dimension");
            CrowdDoors.autoCloseServer(overworld, now + 90, p -> false);
            require(!open(overworld,pos), "overworld door closes after occupancy expires");
            System.out.println("PASS independent doors in two real ServerLevels");
            // No layouts and server compute off. The normal post-tick listener must still finish a pending close.
            CrowdDoors.tryOpenServer(overworld, now - 61, pos);
            pendingDoor = pos;
            deadline = server.getTickCount() + 5;
        } catch (Throwable t) {
            t.printStackTrace();
            System.out.println("FAIL dedicated regression");
            server.halt(false);
        }
    }

    private static BlockPos pendingDoor;
    private static int deadline;

    @SubscribeEvent
    public static void finish(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        if (pendingDoor == null || event.getServer().getTickCount() < deadline) return;
        boolean closed = !open(event.getServer().overworld(), pendingDoor);
        System.out.println(closed ? "PASS pending gate closes without active layouts" : "FAIL unattended door did not close");
        System.out.println(closed && !failed ? "PASS dedicated regression" : "FAIL dedicated regression");
        pendingDoor = null;
        event.getServer().halt(false);
    }

    private static boolean open(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).getValue(FenceGateBlock.OPEN);
    }

    private static void checkFirstScaleUpdate(net.minecraft.server.MinecraftServer server) throws Exception {
        var c = ServerCrowdCompute.class;
        var tick = c.getDeclaredField("serverTick");
        var mspt = c.getDeclaredField("rollingMspt");
        var scale = c.getDeclaredField("lastPerfScale");
        var last = c.getDeclaredField("lastScaleChangeTick");
        for (var f : List.of(tick,mspt,scale,last)) f.setAccessible(true);
        var update = c.getDeclaredMethod("updatePerfScale", net.minecraft.server.MinecraftServer.class);
        update.setAccessible(true);
        tick.setLong(null, 1);
        mspt.setDouble(null, 90);
        update.invoke(null, server);
        require(scale.getDouble(null) < 1 && last.getLong(null) == 1, "first overloaded window ignored");
        tick.setLong(null, 11);
        mspt.setDouble(null, 43);
        update.invoke(null, server);
        require(last.getLong(null) == 1, "changed again within cooldown");
    }

    private static void checkBudgets() throws ReflectiveOperationException {
        var compute = ServerCrowdCompute.class;
        var group = Class.forName(compute.getName() + "$ServerGroup");
        var ctor = group.getDeclaredConstructor(String.class, CrowdData.Emitter.class);
        var requested = group.getDeclaredField("requestedCount");
        var formations = group.getDeclaredField("formationCount");
        var limit = group.getDeclaredField("targetLimit");
        var allocate = compute.getDeclaredMethod("allocateServerBudgets", List.class);
        for (var f : List.of(requested,formations,limit)) f.setAccessible(true);
        ctor.setAccessible(true);
        allocate.setAccessible(true);
        var groups = new ArrayList<Object>();
        for (int i = 0; i < 400; i++) {
            var row = new CrowdData.Emitter();
            row.id = "qa-" + i;
            var g = ctor.newInstance(row.id, row);
            requested.setInt(g, 1);
            formations.setInt(g, i < 160 ? 1 : 0);
            groups.add(g);
        }
        allocate.invoke(null,groups);
        int assigned = 0;
        for (int i = 0; i < groups.size(); i++) {
            int n = limit.getInt(groups.get(i));
            require(n >= 0 && n <= 1 && (i >= 160 || n == 1), "invalid group allocation");
            assigned += n;
        }
        require(assigned == 320, "400 one-person groups allocated " + assigned + " against 320 budget");
        Object small = groups.get(0), large = groups.get(1);
        formations.setInt(small, 0);
        formations.setInt(large, 0);
        requested.setInt(large, 20000);
        allocate.invoke(null, List.of(small, large));
        require(limit.getInt(small) == 1 && limit.getInt(large) == 319, "small layout lost its slot");
    }
}
