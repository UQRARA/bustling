package dev.bustling;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

/** Drive the normal server mover with real block collisions and deterministic actor positions. */
final class ServerMotionRegression {
    private final ServerLevel level;
    private final CrowdData.Emitter road = new CrowdData.Emitter("qa-motion", "line");
    private final Class<?> groupType = Class.forName(ServerCrowdCompute.class.getName() + "$ServerGroup");
    private final Class<?> actorType = Class.forName(ServerCrowdCompute.class.getName() + "$ServerActor");
    private final Object group, actor;
    private final Method step;
    private List<CrowdData.Emitter> roads = List.of(road);
    private final Field tick = field(ServerCrowdCompute.class, "serverTick");
    private final net.minecraft.server.level.ServerPlayer player;

    private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    @SuppressWarnings("unchecked")
    ServerMotionRegression(ServerLevel level) throws ReflectiveOperationException {
        this.level = level;
        player = new net.neoforged.neoforge.common.util.FakePlayer(level,
                FakePlayerFactory.getMinecraft(level).getGameProfile());
        player.setPos(4, 90, 3);
        road.a = new double[]{2.5,90,8.5};
        road.b = new double[]{14.5,90,8.5};
        road.path = List.of(road.a,road.b);
        road.width = 4;
        road.ground = true;
        road.size = 1.875;
        road.speed = 1.4;
        level.getChunkAt(new BlockPos(8, 90, 8));
        for (int x = 1; x <= 15; x++) for (int z = 4; z <= 12; z++)
            level.setBlockAndUpdate(new BlockPos(x,89,z), Blocks.STONE.defaultBlockState());
        var gc = groupType.getDeclaredConstructor(String.class,CrowdData.Emitter.class);
        var ac = actorType.getDeclaredConstructor(int.class,double.class,double.class,double.class,float.class,boolean.class);
        gc.setAccessible(true);
        ac.setAccessible(true);
        group = gc.newInstance(road.id,road);
        actor = ac.newInstance(0,14.5,90,9.2,(float)(Math.PI/2),false);
        ((Map<Integer,Object>)field(groupType,"actors").get(group)).put(0,actor);
        field(actorType,"laneOffset").setDouble(actor,.7);
        field(actorType,"roadProgress").setDouble(actor,11);
        step = ServerCrowdCompute.class.getDeclaredMethod("stepGroup",ServerLevel.class,groupType,List.class,List.class,long.class,double.class,List.class,int.class);
        step.setAccessible(true);
    }

    private void advance(int n, int limit) throws ReflectiveOperationException {
        for (int i=0; i<n; i++) {
            tick.setLong(null,tick.getLong(null)+1);
            ((Map<?,?>)field(ServerCrowdCompute.class,"chairs").get(null)).clear();
            field(ServerCrowdCompute.class,"detoursThisTick").setInt(null,0);
            field(ServerCrowdCompute.class,"detourNanosLeft").setLong(null,4_000_000L);
            step.invoke(null,level,group,roads,List.of(),0L,.05,List.of(player),limit);
        }
    }

    void placement() {
        var crossing = new CrowdData.Emitter("qa-crossing","line");
        crossing.path = List.of(new double[]{1,90,7},new double[]{14,90,7},new double[]{7,98,1},new double[]{7,98,14});
        crossing.a = crossing.path.getFirst();
        crossing.b = crossing.path.getLast();
        for (double y : new double[]{90,98}) if (PathBranches.spawnReference(crossing,7,y,7) != y)
            throw new AssertionError("stacked path selected another deck");
        var base = new BlockPos(7,90,8);
        for (int y=90;y<99;y++) level.setBlockAndUpdate(base.atY(y),Blocks.AIR.defaultBlockState());
        try {
            level.setBlockAndUpdate(base.above(3),Blocks.STONE.defaultBlockState());
            if (probe(road) != 90) throw new AssertionError("selected upper deck instead of ground");
            level.setBlockAndUpdate(base,Blocks.STONE.defaultBlockState());
            if (probe(road) != 91) throw new AssertionError("lost +1 surface");
            level.setBlockAndUpdate(base.above(),Blocks.STONE.defaultBlockState());
            if (Double.isFinite(probe(road))) throw new AssertionError("spawned above +1");
            level.setBlockAndUpdate(base.above(),Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(base.above(3),Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(base,Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(base.below(),Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(base.below(2),Blocks.STONE.defaultBlockState());
            if (probe(road) != 89) throw new AssertionError("lost -1 surface");
            for (var block : List.of(Blocks.OAK_FENCE,Blocks.COBBLESTONE_WALL,Blocks.OAK_FENCE_GATE)) {
                level.setBlockAndUpdate(base.below(),block.defaultBlockState());
                if (Double.isFinite(probe(road))) throw new AssertionError("spawn on "+block);
            }
            level.setBlockAndUpdate(base.below(),Blocks.STONE.defaultBlockState());
            var area = new CrowdData.Emitter("qa-slope","region");
            area.ground = true;
            area.polygon = List.of(new double[]{7.5,90,6}, new double[]{14,97,6},
                    new double[]{14,97,11},new double[]{7.5,90,11});
            LayoutSurface.bounds(area);
            level.setBlockAndUpdate(base,Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(base.above(),Blocks.STONE.defaultBlockState());
            if (Double.isFinite(probe(area))) throw new AssertionError("used global polygon bounds");
        } finally {
            for (int y=90;y<99;y++) level.setBlockAndUpdate(base.atY(y),Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(base.below(),Blocks.STONE.defaultBlockState());
        }
    }

    private double probe(CrowdData.Emitter row) {
        LevelNavigation.invalidateCaches();
        CrowdBarrier.clear();
        return LevelNavigation.spawnFloor(level,row,List.of(),java.util.Set.of(),7.5,90,8.5,.3,1.875,72,104);
    }

    void relief() {
        var escape = new CrowdRelief();
        for (int i=1; i<=40; i++) {
            if (!escape.sample(i,0,.01*(i%2),0)) continue;
            escape.observe(0,.5);
            escape.observe(.4,.5);
            escape.observe(-.4,.5);
            escape.choose(0,(x,z) -> z < 0);
        }
        if (!escape.escaping(40) || Math.cos(escape.heading()) >= 0)
            throw new AssertionError("trapped walker did not turn away from congestion");
        escape.sample(70,0,0,0);
        if (escape.escaping(70)) throw new AssertionError("stale escape after inactivity");
        for (int t=71; t<200; t++) if (escape.sample(t,0,(t-70)*.05,0))
            throw new AssertionError("normal progress activated escape");
    }

    void points() throws ReflectiveOperationException {
        var rule = field(ServerCrowdCompute.class,"behavior");
        var previous = rule.get(null);
        road.dim = "minecraft:overworld";
        road.count = 10;
        var point = InfoPoints.create(road.dim,new net.minecraft.world.phys.Vec3(9.5,90,9.2));
        point.pointType = InfoPoints.Type.INTEREST.key();
        point.pointRadius = 8.0;
        point.pointWeight = 1.0;
        var rules = new BehaviorRules();
        rules.standingPercent = 100;
        rule.set(null,BehaviorRules.parse(rules.encode()));
        try {
            advance(24,1);
            if (Math.abs(x()-14.5)>.001) throw new AssertionError("standing moved "+x());
            var rows = List.of(road,point);
            PathBranches.enterServerScope(rows,701);
            PointInfluence.refresh(null,701);
            advance(85,1);
            if (x() > 12 || !((PointInfluence.Visit)field(actorType,"visit").get(actor)).staying())
                throw new AssertionError("interest did not hold "+x());
            point.pointType = InfoPoints.Type.AVERSION.key();
            point.pointRadius = 4.0;
            PathBranches.enterServerScope(rows,702);
            PointInfluence.refresh(null,702);
            double near = x();
            advance(28,1);
            if (x() < near+.65) throw new AssertionError("no outward escape "+x());
        } finally {
            PointInfluence.clearServer();
            PointCoverage.clearServer();
            PathBranches.exitServerScope();
            rule.set(null,previous);
        }
    }

    void sleeping() throws ReflectiveOperationException {
        var pos = new BlockPos(13,90,9);
        var before = level.getDayTime();
        try {
            level.setDayTime(18000);
            var bed = Blocks.RED_BED.defaultBlockState().setValue(net.minecraft.world.level.block.BedBlock.FACING,net.minecraft.core.Direction.WEST);
            level.setBlock(pos,bed,2);
            level.setBlock(pos.west(),bed.setValue(net.minecraft.world.level.block.BedBlock.PART,
                    net.minecraft.world.level.block.state.properties.BedPart.HEAD),2);
            LevelNavigation.invalidateCaches();
            if (CrowdBed.spot(level,pos)==null) throw new AssertionError("invalid test bed");
            advance(20,1);
            var state = field(actorType,"bed");
            if (state.get(actor)==null) throw new AssertionError("missed bed x="+x());
            level.setDayTime(6000);
            advance(1,1);
            if (state.get(actor)!=null || x()<14.3) throw new AssertionError("daylight exit x="+x());
        } finally {
            level.setDayTime(before);
            level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(pos.west(),Blocks.AIR.defaultBlockState());
            LevelNavigation.invalidateCaches();
        }
    }

    void behavior() throws ReflectiveOperationException {
        var rule = field(ServerCrowdCompute.class,"behavior");
        var previous = rule.get(null);
        var pos = new BlockPos(13,90,9);
        try {
            var rules = BehaviorRules.parse("environment=true\nchance=100\nFULL=minecraft:oak_planks\nclear=0\nrain=0\nsnow=0\n");
            rule.set(null,rules);
            if (!BehaviorRules.parse(rules.encode()).encode().equals(rules.encode())) throw new AssertionError("settings roundtrip");
            var count = ServerCrowdCompute.class.getDeclaredMethod("environmentalCount", ServerLevel.class,groupType,int.class,net.minecraft.server.level.ServerPlayer.class);
            count.setAccessible(true);
            field(groupType,"formationCount").setInt(group,5);
            if ((int)count.invoke(null,level,group,105,player)!=5) throw new AssertionError("formation lost to weather");
            rules.environment=false;
            tick.setLong(null,tick.getLong(null)+320);
            if ((int)count.invoke(null,level,group,105,player)!=105) throw new AssertionError("population did not recover");
            level.setBlockAndUpdate(pos,Blocks.OAK_PLANKS.defaultBlockState());
            LevelNavigation.invalidateCaches();
            advance(1,1);
            var seat=field(actorType,"seat");
            if (seat.get(actor)==null) throw new AssertionError("missed nearby chair");
            advance(190,1);
            if (seat.get(actor)==null) throw new AssertionError("left early");
            field(actorType,"leaveAt").setLong(actor,tick.getLong(null));
            advance(1,1);
            if (seat.get(actor)!=null || x()<14.3) throw new AssertionError("did not exit beside chair, x="+x());
        } finally {
            rule.set(null,previous);
            level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
            LevelNavigation.invalidateCaches();
        }
    }

    private double x() throws ReflectiveOperationException { return field(actorType,"x").getDouble(actor); }

    @SuppressWarnings("unchecked")
    void playerContact() throws ReflectiveOperationException {
        var server = level.getServer();
        ServerCrowdCompute.setEnabled(server,true,server.createCommandSourceStack());
        ServerCrowdCompute.setRagdollMode(server,true);
        var hp = (Map<Integer,Float>)field(groupType,"hp").get(group);
        hp.put(0, .5f);
        field(actorType,"idleSpawn").setBoolean(actor,true);
        player.setPos(x()-.15,90,9.2);
        player.setSprinting(true);
        player.setDeltaMovement(.5,0,0);
        try {
            advance(120,1);
            if (field(actorType,"recoverAt").getLong(actor)<=tick.getLong(null)
                    || hp.get(0)!=.5f || !((Map<?,?>)field(groupType,"deadDay").get(group)).isEmpty()
                    || field(actorType,"aggroPlayerId").getInt(actor)!=-1)
                throw new AssertionError("sprint collision affected health, death or target");
        } finally {
            player.setDeltaMovement(0,0,0);
            player.setSprinting(false);
            ServerCrowdCompute.setEnabled(server,false,server.createCommandSourceStack());
        }
    }

    // FakePlayer has no network channels by default. Only scenarios for a
    // participating client receive the four negotiated crowd channels.
    private void connectPeer() {
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND) {
            @Override public boolean isConnected() { return true; }
        };
        player.connection = new net.minecraft.server.network.ServerGamePacketListenerImpl(level.getServer(),connection,
                player, net.minecraft.server.network.CommonListenerCookie.createInitial(player.getGameProfile(),false)) {
            @Override public boolean hasChannel(net.minecraft.resources.ResourceLocation id) {
                return id.equals(LayoutPayloads.ServerComputeState.TYPE.id()) || id.equals(LayoutPayloads.CrowdComputeSync.TYPE.id())
                        || id.equals(LayoutPayloads.RagdollState.TYPE.id()) || id.equals(LayoutPayloads.CrowdHitBroadcast.TYPE.id());
            }
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet) {}
        };
    }

    void playerMemory() throws ReflectiveOperationException {
        connectPeer();
        var server = level.getServer();
        ServerCrowdCompute.setEnabled(server,true,server.createCommandSourceStack());
        ServerCrowdCompute.setRagdollMode(server,true);
        player.setPos(3,90,8.5);
        level.addNewPlayer(player);
        try {
            var id = field(actorType,"aggroPlayerId");
            id.setInt(actor,player.getId());
            field(actorType,"aggroUntil").setLong(actor,tick.getLong(null)+2);
            field(actorType,"idleSpawn").setBoolean(actor,true);
            advance(320,1);
            if (id.getInt(actor)!=player.getId()) throw new AssertionError("expired inside road");
            player.setPos(3,90,15);
            advance(100,1);
            if (id.getInt(actor)<0) throw new AssertionError("early exit expiry");
            player.setPos(3,90,8.5);
            advance(200,1);
            if (id.getInt(actor)<0) throw new AssertionError("re-entry did not cancel timer");
            player.setPos(3,90,15);
            advance(ServerCrowdCompute.PLAYER_EXIT_TICKS+1,1);
            if (id.getInt(actor)>=0) throw new AssertionError("retained after leaving");
        } finally {
            level.removePlayerImmediately(player,net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
            ServerCrowdCompute.setEnabled(server,false,server.createCommandSourceStack());
        }
    }

    void regionGoals() throws ReflectiveOperationException {
        road.type = "region";
        road.path = List.of();
        road.a = new double[]{0,90,0};
        road.b = new double[]{50,90,40};
        var bounds = ServerCrowdCompute.class.getDeclaredMethod("refreshBounds",groupType,CrowdData.Emitter.class);
        var pick = ServerCrowdCompute.class.getDeclaredMethod("pickNewWanderGoal",groupType,List.class,actorType);
        bounds.setAccessible(true);
        pick.setAccessible(true);
        bounds.invoke(null,group,road);
        field(actorType,"x").setDouble(actor,49.5);
        field(actorType,"z").setDouble(actor,20);
        field(actorType,"heading").setDouble(actor,Math.PI/2);
        var goalX = field(actorType,"goalX");
        var goalZ = field(actorType,"goalZ");
        int edge = 0;
        for (int i=0;i<512;i++) {
            pick.invoke(null,group,List.of(),actor);
            double x = goalX.getDouble(actor), z = goalZ.getDouble(actor);
            if (!PathBranches.inside(road,x,z,.3)) throw new AssertionError("invalid region target");
            if (x < 1 || x > 49 || z < 1 || z > 39) edge++;
        }
        if (edge>32) throw new AssertionError("region boundary bias "+edge+"/512");
        System.out.println("PASS edge-facing region targets within one block of edge: "+edge+"/512");
    }

    void branches() throws ReflectiveOperationException {
        double[] hub = {8.5,90,8.5};
        road.path = List.of(road.a,hub,road.b);
        road.pathJunctions = Map.of(1,"junction");
        var spur = new CrowdData.Emitter("qa-spur","line");
        spur.a = hub;
        spur.b = new double[]{8.5,90,12};
        spur.path = List.of(hub,spur.b);
        spur.branchAt = "junction";
        spur.width = road.width;
        roads = List.of(road,spur);
        PathBranches.enterServerScope(roads,121);
        try {
            if (PathBranches.roads(road).size()!=2) throw new AssertionError("not connected");
            int[] bins = new int[5];
            var distribution = new ServerCrowdCompute.RoadDistribution(roads);
            for (int i=0;i<550;i++) {
                var seed = distribution.sample((i+.5)/550);
                bins[seed.index()==1?4:(int)(seed.progress()/3)]++;
            }
            if (!java.util.Arrays.equals(bins,new int[]{120,120,120,120,70}))
                throw new AssertionError("weighting "+java.util.Arrays.toString(bins));
            Field roadId = field(actorType,"roadIdx"), z = field(actorType,"z");
            field(actorType,"x").setDouble(actor,4.5);
            field(actorType,"roadProgress").setDouble(actor,2);
            boolean entered = false, returned = false;
            for (int i=0;i<2600;i++) {
                advance(1,1);
                if (roadId.getInt(actor)==1 && z.getDouble(actor)>10.8) entered=true;
                if (entered && roadId.getInt(actor)==0 && Math.abs(x()-8.5)>2.4) {
                    returned=true;
                    break;
                }
            }
            if (!returned) throw new AssertionError("branch traversal entered="+entered+" id="+roadId.getInt(actor)
                    +" pos="+x()+","+z.getDouble(actor)+" progress="+field(actorType,"roadProgress").getDouble(actor));
        } finally {
            PathBranches.exitServerScope();
            PathBranches.clearServer();
        }
    }

    void influence() throws ReflectiveOperationException {
        // The blocked-waypoint scenario leaves a wall with one narrow opening.
        // Test signed player interaction on a clear lane, independent of that door.
        for (int z=3; z<=13; z++) for (int y=90; y<=93; y++)
            level.setBlockAndUpdate(new BlockPos(8,y,z), Blocks.AIR.defaultBlockState());
        LevelNavigation.invalidateCaches();
        connectPeer();
        var server = level.getServer();
        ServerCrowdCompute.setEnabled(server,true,server.createCommandSourceStack());
        ServerCrowdCompute.setRagdollMode(server,true);
        try {
            player.setPos(4,90,9.2);
            field(actorType,"x").setDouble(actor,10);
            field(actorType,"yaw").setFloat(actor,(float)-Math.PI/2);
            field(actorType,"heading").setDouble(actor,-Math.PI/2);
            ServerCrowdCompute.setInfluence(player,-30);
            advance(24,1);
            double near = x();
            if (near >= 9.35 || field(actorType,"followingId").getInt(actor)!=player.getId())
                throw new AssertionError("signed attraction "+near+" follower="+field(actorType,"followingId").getInt(actor)+" expected="+player.getId()+" tick="+tick.getLong(null));
            ServerCrowdCompute.setInfluence(player,30);
            advance(35,1);
            if (x() < near + .5) throw new AssertionError("signed avoidance "+x());
            double bearing = Math.atan2(player.getX()-x(),player.getZ()-field(actorType,"z").getDouble(actor));
            // Actor zero walks away. Only the backpedal style may keep watching.
            if (Math.cos(field(actorType,"yaw").getFloat(actor)-bearing)>-.5)
                throw new AssertionError("walker faced player during retreat");
            ServerCrowdCompute.setInfluence(player,0);
            advance(1,1);
            if (field(actorType,"followingId").getInt(actor)!=-1) throw new AssertionError("stale visitor");
        } finally {
            ServerCrowdCompute.setInfluence(player,0);
            ServerCrowdCompute.setEnabled(server,false,server.createCommandSourceStack());
        }
    }

    // Two opposed columns on the same centreline. Check every actor, so one
    // walker looping across the counting line cannot mask a blocked tail.
    @SuppressWarnings("unchecked")
    void crossing(boolean area, boolean fear, boolean combat, boolean door) throws ReflectiveOperationException {
        var server = level.getServer();
        ServerCrowdCompute.setEnabled(server,true,server.createCommandSourceStack());
        ServerCrowdCompute.setRagdollMode(server,combat);
        try {
            for (int z=3;z<=13;z++) for (int y=90;y<=93;y++)
                level.setBlockAndUpdate(new BlockPos(8,y,z), (door && z!=8 ? Blocks.STONE : Blocks.AIR).defaultBlockState());
            LevelNavigation.invalidateCaches();
            if (area) {
                road.type = "region";
                road.a = new double[]{1.5,90,4.5};
                road.b = new double[]{15,90,12.5};
                road.path = List.of();
            }
            if (fear) {
                var pos = Class.forName(ServerCrowdCompute.class.getName()+"$DeathPos")
                        .getDeclaredConstructor(double.class,double.class,double.class);
                pos.setAccessible(true);
                for (int id : new int[]{40,41}) {
                    ((Map<Integer,Object>)field(groupType,"deadSites").get(group)).put(id,pos.newInstance(id==40?5.5:11.5,90,8.5));
                    ((Map<Integer,Long>)field(groupType,"deadDay").get(group)).put(id,0L);
                }
            }
            var ac = actorType.getDeclaredConstructor(int.class,double.class,double.class,double.class,float.class,boolean.class);
            ac.setAccessible(true);
            Map<Integer,Object> actors = (Map<Integer,Object>)field(groupType,"actors").get(group);
            int count = fear ? 1 : 12;
            boolean[] passed = new boolean[count];
            for (int i=0;i<count;i++) {
                int dir = i%2==0 ? 1 : -1;
                double px = fear ? 8.5 : 8.5-dir*(1.05+.8*(i/2));
                var body = ac.newInstance(i,px,90,8.5,(float)(dir*Math.PI/2),false);
                actors.put(i,body);
                field(actorType,"heading").setDouble(body,dir*Math.PI/2);
                field(actorType,"roadProgress").setDouble(body,px-2.5);
                field(actorType,"roadDirection").setInt(body,dir);
                field(actorType,"goalX").setDouble(body,8.5+dir*6);
                field(actorType,"goalZ").setDouble(body,8.5);
                field(actorType,"goalUntil").setLong(body,Long.MAX_VALUE);
            }
            Field x = field(actorType,"x"), z = field(actorType,"z");
            double minGap = Double.POSITIVE_INFINITY;
            Field hidden = field(actorType,"hidden");
            int through = 0;
            for (int t=0;t<(door?400:180);t++) {
                advance(1,count);
                for (int i=0;i<count;i++) {
                    Object a = actors.get(i);
                    if (hidden.getBoolean(a)) throw new AssertionError("hidden at "+t+" actor "+i+" pos "+x.getDouble(a)+","+z.getDouble(a));
                    double dx = x.getDouble(a)-8.5, dz = z.getDouble(a)-8.5;
                    if (!passed[i] && (fear ? (area ? Math.hypot(dx,dz) : Math.abs(dx))>3.5
                            : dx*(i%2==0?1:-1)>1.5)) {
                        passed[i]=true;
                        through++;
                    }
                    for(int j=0;j<i;j++) minGap = Math.min(minGap,Math.hypot(x.getDouble(actors.get(j))-x.getDouble(a),
                            z.getDouble(actors.get(j))-z.getDouble(a)));
                }
            }
            for (int i=0;i<count;i++) if (!passed[i]) {
                var a=actors.get(i);
                System.out.println("FAIL actor "+i+" pos="+x.getDouble(a)+","+z.getDouble(a)
                        +" goal="+field(actorType,"goalX").get(a)+","+field(actorType,"goalZ").get(a)
                        +" until="+field(actorType,"goalUntil").get(a)+" stuck="+field(actorType,"stuckTicks").get(a)
                        +" wait="+field(actorType,"crowdWait").get(a)+" tick="+tick.getLong(null));
            }
            if (through < count || count > 1 && minGap < (combat ? .599 : .35))
                throw new AssertionError("crossing: "+through+"/"+count+" gap="+minGap);
            System.out.println("PASS " + (area ? "area" : "road") + (fear ? " midpoint escape" :
                    (door ? " single opening" : " open crossing") + " combat=" + combat + " passed=" + through + " minGap=" + minGap));
        } finally {
            ServerCrowdCompute.setEnabled(server,false,server.createCommandSourceStack());
        }
    }

    @SuppressWarnings("unchecked")
    void excursion(boolean area) throws ReflectiveOperationException {
        if (area) {
            road.type = "region";
            road.a = new double[]{1,90,6};
            road.b = new double[]{15,90,10};
            road.path = List.of();
        }
        var ctor = Class.forName(ServerCrowdCompute.class.getName()+"$DeathPos")
                .getDeclaredConstructor(double.class,double.class,double.class);
        ctor.setAccessible(true);
        var sites = (Map<Integer,Object>)field(groupType,"deadSites").get(group);
        sites.put(3,ctor.newInstance(14.5,90,7.2));
        ((Map<Integer,Long>)field(groupType,"deadDay").get(group)).put(3,0L);
        var away = (CrowdExcursion)field(actorType,"away").get(actor);
        var z = field(actorType,"z");
        for (int x=10; x<=15; x++) for (int y=90;y<=92;y++)
            level.setBlockAndUpdate(new BlockPos(x,y,12),Blocks.STONE.defaultBlockState());
        LevelNavigation.invalidateCaches();
        try {
            double peak = 0;
            for (int i=0; i<35;i++) {
                advance(1,1);
                peak = Math.max(peak,z.getDouble(actor));
            }
            if (!away.active || peak<=10.95 || peak>11.71 || field(actorType,"hidden").getBoolean(actor))
                throw new AssertionError("fence/wall peak="+peak+" away="+away.active);
            var reaction=(CrowdPanic)field(actorType,"panic").get(actor);
            if (!reaction.active) throw new AssertionError("missing panic state");
            sites.clear();
            advance(90,1);
            if (reaction.active || reaction.crouching) throw new AssertionError("panic did not clear");
            if (away.active || !PathBranches.insideTravelArea(road,x(),z.getDouble(actor),.30))
                throw new AssertionError("did not rejoin after panic "+x()+","+z.getDouble(actor));
        } finally {
            for (int x=10;x<=15;x++) for (int y=90;y<=92;y++)
                level.setBlockAndUpdate(new BlockPos(x,y,12),Blocks.AIR.defaultBlockState());
            LevelNavigation.invalidateCaches();
        }
    }

    void swingingDoor() {
        var base = new BlockPos(8,90,8);
        for (var pos : BlockPos.betweenClosed(base.offset(-1,0,-1),base.offset(1,2,1)))
            level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
        CrowdGround.clear();
        long now = level.getGameTime();
        try {
            for (var facing : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                for (var hinge : net.minecraft.world.level.block.state.properties.DoorHingeSide.values()) {
                    var door = Blocks.OAK_DOOR.defaultBlockState()
                            .setValue(net.minecraft.world.level.block.DoorBlock.FACING,facing)
                            .setValue(net.minecraft.world.level.block.DoorBlock.HINGE,hinge);
                    level.setBlock(base,door,2);
                    level.setBlock(base.above(),door.setValue(net.minecraft.world.level.block.DoorBlock.HALF,
                            net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER),2);
                    var leaf = door.setValue(net.minecraft.world.level.block.DoorBlock.OPEN,true)
                            .getCollisionShape(level,base).bounds().move(base);
                    double x = 8.5+(leaf.getCenter().x-8.5)*.55;
                    double z = 8.5+(leaf.getCenter().z-8.5)*.55;
                    var body = new net.minecraft.world.phys.AABB(x-.30,90.025,z-.30,x+.30,91.87,z+.30);
                    if (level.getBlockCollisions(null,body).iterator().hasNext()) throw new AssertionError("fixture behind door "+facing+" "+hinge+" "+body);
                    if (!CrowdDoors.tryOpenServer(level,now += 6,base))
                        throw new AssertionError("door did not open");
                    if (!level.getBlockCollisions(null,body).iterator().hasNext()) throw new AssertionError("leaf missed actor "+facing+" "+hinge+" "+level.getBlockState(base));
                    if (CrowdGround.occupied(level,body)) throw new AssertionError("retired during door swing");
                    LevelNavigation.invalidateCaches();
                    for (boolean filter : new boolean[]{false,true}) {
                        road.groundBlocks = filter ? List.of("minecraft:stone") : List.of();
                        double[] pos = {x,90,z,0};
                        boolean[] flags = {false,false,false};
                        LevelNavigation.settle(level,road,pos,flags,.3,1.875,1,true,.05);
                        if (flags[2] || pos[1]!=90 || !LevelNavigation.clear(level,pos[0],90,pos[2],.3,1.875)
                                || Math.hypot(x-pos[0],z-pos[2]) > .4) throw new AssertionError("swing "+facing+" "+hinge);
                        if (!LevelNavigation.settle(level,road,pos,flags,.3,1.875,1,true,.05))
                            throw new AssertionError("cannot resume");
                    }
                    level.removeBlock(base,false);
                    level.removeBlock(base.above(),false);
                }
            }
            level.setBlockAndUpdate(base,Blocks.STONE.defaultBlockState());
            CrowdGround.invalidate(base);
            if (!CrowdGround.occupied(level,new net.minecraft.world.phys.AABB(8.2,90.03,8.2,8.8,91.8,8.8)))
                throw new AssertionError("solid wall skipped");
        } finally {
            level.removeBlock(base,false);
            level.removeBlock(base.above(),false);
            LevelNavigation.invalidateCaches();
            CrowdGround.invalidate(base);
        }
    }

    void cover() {
        var reaction = new CrowdPanic();
        BlockPos a = new BlockPos(9,91,8), b = new BlockPos(8,90,9), c = new BlockPos(9,90,8);
        try {
            if (reaction.hide(level,1,0,8.5,90,8.5,12.5,91.6,8.5,true) || !reaction.active)
                throw new AssertionError("open ground");
            if (reaction.facing(8.5,8.5,-1) != -1) throw new AssertionError("watching source on open ground");
            BlockPos far = new BlockPos(11,91,8);
            level.setBlockAndUpdate(far,Blocks.STONE.defaultBlockState());
            try {
                if (reaction.hide(level,6,0,8.5,90,8.5,13.5,91.6,8.5,true)) throw new AssertionError("distant wall on plain");
            } finally { level.removeBlock(far,false); }
            reaction.reset();
            level.setBlockAndUpdate(a,Blocks.STONE.defaultBlockState());
            if (!reaction.hide(level,7,0,8.5,90,8.5,12.5,91.6,8.5,true)) throw new AssertionError("concealed");
            if (Math.abs(reaction.facing(8.5,8.5,0)-Math.PI/2)>1e-6) throw new AssertionError("wrong cover bearing");
            if (reaction.hide(level,8,0,8.5,90,8.5,12.1,91.6,8.5,true) || !reaction.fleeing(8))
                throw new AssertionError("approach did not break cover");
            if (reaction.facing(8.5,8.5,-1) != -1) throw new AssertionError("fleeing backwards");
            if (reaction.hide(level,13,0,8.5,90,8.5,12.1,91.6,8.5,true))
                throw new AssertionError("immediate recrouch");
            reaction.reset();
            level.removeBlock(a,false);
            if (reaction.hide(level,14,0,8.5,90,8.5,12.5,91.6,8.5,true)) throw new AssertionError("cover removed");
            level.setBlockAndUpdate(b,Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(c,Blocks.STONE.defaultBlockState());
            if (!reaction.hide(level,21,0,8.5,90,8.5,3.5,91.6,8.5,true)) throw new AssertionError("corner");
            if (reaction.hide(level,22,0,8.5,90,8.5,3.5,91.6,8.5,false)) throw new AssertionError("airborne");
            reaction.reset();
            if (reaction.active || reaction.crouching) throw new AssertionError("still hiding");
        } finally {
            for (var pos : List.of(a,b,c)) level.removeBlock(pos,false);
        }
        road.count=5;
        for (String label : List.of("Night Watch","城防队")) {
            road.teams=List.of(new CrowdTeams.Team(CrowdTeams.Mode.COLUMN,2,null,1,label,null,null,null));
            var name=CrowdAttribution.group(road,0);
            if (name==null || !name.getString().equals(label) || CrowdAttribution.group(road,3)!=null)
                throw new AssertionError("wrong group");
            var message=CrowdAttribution.named(level.damageSources().generic(), name).getLocalizedDeathMessage(player);
            if (!message.getString().contains(label)) throw new AssertionError("missing team name in " + message);
        }
        road.teams=List.of(new CrowdTeams.Team(CrowdTeams.Mode.WANDER,2));
        if (CrowdAttribution.group(road,0)!=null) throw new AssertionError("wandering team retaliated");
    }

    void endpoint() throws ReflectiveOperationException {
        advance(35,1);
        double z = field(actorType,"z").getDouble(actor);
        if (x() > 13.5 || Math.abs(z-9.2) > .35)
            throw new AssertionError("walker failed to depart endpoint in its lane: x="+x()+" z="+z);
    }

    void blocked() throws ReflectiveOperationException {
        // Stand at contact with a wall wider than the road, with a fixed waypoint behind it.
        for (int z=3; z<=13; z++) for (int y=90; y<=93; y++)
            level.setBlockAndUpdate(new BlockPos(8,y,z), Blocks.STONE.defaultBlockState());
        LevelNavigation.invalidateCaches();
        field(actorType,"x").setDouble(actor,7.6999);
        field(actorType,"z").setDouble(actor,9.5);
        field(actorType,"route").set(actor,List.of(new double[]{12,90,9.5}));
        double movement = 0;
        float last = field(actorType,"yaw").getFloat(actor);
        for(int i=0;i<40;i++) {
            advance(1,1);
            float yaw = field(actorType,"yaw").getFloat(actor);
            movement += Math.abs(Math.atan2(Math.sin(yaw-last),Math.cos(yaw-last)));
            last=yaw;
        }
        if (movement > .1) throw new AssertionError("unreachable waypoint produced stationary rotation "+movement);
        for(int y=90;y<=93;y++) level.setBlockAndUpdate(new BlockPos(8,y,9), Blocks.AIR.defaultBlockState());
        LevelNavigation.invalidateCaches();
        advance(30,1);
        if(x()<9) throw new AssertionError("walker stayed stuck after opening was cleared");
    }

    void lod() throws ReflectiveOperationException {
        var radius = field(ServerCrowdCompute.class, "activeCalcRadius");
        int saved = radius.getInt(null);
        long start = tick.getLong(null);
        try {
            radius.setInt(null, 96);
            var period = ServerCrowdCompute.class.getDeclaredMethod("simulationPeriod", List.class, actorType);
            period.setAccessible(true);
            for (double distance : new double[]{28, 28.01, 52, 52.01, 96, 96.01}) {
                player.setPos(x() - distance, 90, 9.2);
                int expected = distance <= 28 ? 1 : distance <= 52 ? 2 : distance <= 96 ? 4 : 0;
                if ((int)period.invoke(null, List.of(player),actor) != expected)
                    throw new AssertionError("incorrect LOD at " + distance);
            }
            for (int tier : new int[]{1,2,4}) {
                tick.setLong(null, 100);
                field(actorType,"x").setDouble(actor,5.5);
                field(actorType,"z").setDouble(actor,9.2);
                field(actorType,"roadProgress").setDouble(actor,3);
                field(actorType,"lastStep").setLong(actor,100);
                player.setPos(5.5-(tier == 1 ? 0 : tier == 2 ? 38 : 65),90,9.2);
                int moves = 0;
                for (int i=0; i<20; i++) {
                    double oldX=x();
                    advance(1,1);
                    if (x()!=oldX) moves++;
                }
                if (moves!=20/tier || Math.abs(x()-6.9)>.015)
                    throw new AssertionError("LOD "+tier+" moved "+moves+" times, ended at "+x());
            }
            var cell = new LevelNavigation.StandingCell();
            ServerCrowdCompute.setEnabled(level.getServer(), true, level.getServer().createCommandSourceStack());
            cell.remember(level, 4.5,90,8.5,false,.3,1.8,10,0);
            if (!cell.matches(4.6,90,8.5,11) || cell.matches(5.6,90,8.5,11) || cell.matches(4.5,90,8.5,32))
                throw new AssertionError("floor cache cell or TTL incorrect");
            var floor = new BlockPos(4,89,8);
            level.removeBlock(floor,false);
            if (cell.matches(4.5,90,8.5,11)) throw new AssertionError("server block edit left stale support");
            level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
            // Two paths with the same enclosing grid bounds skim opposite sides of a stone pillar.
            var pillar = new BlockPos(5,90,9);
            level.setBlockAndUpdate(pillar,Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(pillar.above(),Blocks.STONE.defaultBlockState());
            double clear = LevelNavigation.trace(level,null,List.of(),java.util.Set.of(),
                    4.80,90,8.51,4.51,8.80,.30,1.8,true,true,false);
            double blocked = LevelNavigation.trace(level,null,List.of(),java.util.Set.of(),
                    4.51,90,8.51,4.80,8.80,.30,1.8,true,true,false);
            if (!Double.isFinite(clear) || Double.isFinite(blocked))
                throw new AssertionError("cached sweep lost exact path clearance");
            level.removeBlock(pillar.above(),false);
            level.removeBlock(pillar,false);
            if (!Double.isFinite(LevelNavigation.trace(level,null,List.of(),java.util.Set.of(),
                    4.51,90,8.51,4.80,8.80,.30,1.8,true,true,false)))
                throw new AssertionError("removed pillar remained in sweep cache");
        } finally {
            ServerCrowdCompute.setEnabled(level.getServer(), false, level.getServer().createCommandSourceStack());
            radius.setInt(null,saved);
            tick.setLong(null,start);
        }
    }

    @SuppressWarnings("unchecked")
    void modes() throws ReflectiveOperationException {
        var server = level.getServer();
        var source = server.createCommandSourceStack();
        var compute = ServerCrowdCompute.class;
        ServerCrowdCompute.setEnabled(server, false, source);
        ServerCrowdCompute.setRagdollMode(server, true);
        if (ServerCrowdCompute.combatActive()) throw new AssertionError("ragdolls ran without sync");

        ServerCrowdCompute.setEnabled(server, true, source);
        String dim = level.dimension().location().toString();
        var groups = (Map<String,Object>)field(compute,"GROUPS").get(null);
        groups.put(dim + ":" + road.id,group);
        field(groupType,"activeLimit").setInt(group,1);
        var hit = new LayoutPayloads.CrowdHitRequest(dim,road.id,0,1,3f,1f,false,false,(byte)0,5,90,8,1,0,0);
        var hp = (Map<Integer,Float>)field(groupType,"hp").get(group);
        ServerCrowdCompute.setRagdollMode(server,true);
        ServerCrowdCompute.handleClientHit(player,hit);
        if (!hp.isEmpty()) throw new AssertionError("unnegotiated client changed hit points");
        ServerCrowdCompute.setRagdollMode(server,false);
        connectPeer();
        ServerCrowdCompute.handleClientHit(player,hit);
        advance(1,1);
        if (!hp.isEmpty() || field(actorType,"body").get(actor) != null)
            throw new AssertionError("position-only crowd processed a hit or collision body");
        ServerCrowdCompute.setRagdollMode(server,true);
        ServerCrowdCompute.handleClientHit(player,hit);
        if (!ServerCrowdCompute.combatActive() || !hp.containsKey(0))
            throw new AssertionError("synced ragdolls did not receive hits");

        var target = net.minecraft.world.entity.EntityType.COW.create(level);
        target.setPos(13,90,9);
        level.addFreshEntity(target);
        field(actorType,"aggroPlayerId").setInt(actor,target.getId());
        field(actorType,"aggroUntil").setLong(actor,tick.getLong(null)+40);
        var strike = new LayoutPayloads.CrowdStrikeRequest(dim,road.id,0,target.getId(),2,0,0,0,false,14,91,9);
        float before = target.getHealth();
        ServerCrowdCompute.handleWalkerStrike(player,strike);
        if (target.getHealth()!=before) throw new AssertionError("civilian attacked");
        var teamType = Class.forName(compute.getName()+"$ServerTeam");
        var tc = teamType.getDeclaredConstructor(int[].class,CrowdTeams.Pattern.class,double.class);
        tc.setAccessible(true);
        field(actorType,"team").set(actor,tc.newInstance(new int[]{0},CrowdTeams.pattern(CrowdTeams.Mode.COLUMN,1),1.4));
        ServerCrowdCompute.handleWalkerStrike(player,strike);
        if (target.getHealth()>=before) throw new AssertionError("formation attack was lost");
        target.setPos(14,90,13);
        advance(23,1);
        if (field(actorType,"aggroPlayerId").getInt(actor)!=target.getId()
                || field(actorType,"z").getDouble(actor) <= 10.5) throw new AssertionError("formation did not cross the fence");
        target.setPos(14,90,60);
        advance(23,1);
        if (field(actorType,"aggroPlayerId").getInt(actor)!=-1) throw new AssertionError("retained lost target");
        advance(70,1);
        if (((CrowdExcursion)field(actorType,"away").get(actor)).active
                || !PathBranches.insideTravelArea(road,x(),field(actorType,"z").getDouble(actor),.30))
            throw new AssertionError("did not rejoin after target loss");
        field(actorType,"aggroPlayerId").setInt(actor,target.getId());
        field(actorType,"aggroUntil").setLong(actor,tick.getLong(null)+40);
        target.setPos(11,90,9);
        field(actorType,"aggroUntil").setLong(actor,tick.getLong(null)+3);
        advance(5,1);
        if (field(actorType,"aggroPlayerId").getInt(actor)!=-1) throw new AssertionError("idle timer refreshed itself");
        field(actorType,"aggroPlayerId").setInt(actor,target.getId());
        field(actorType,"aggroUntil").setLong(actor,tick.getLong(null)+40);
        target.discard();
        advance(1,1);
        if (field(actorType,"aggroPlayerId").getInt(actor)!=-1) throw new AssertionError("retargeted observer");
        var environment = new LayoutPayloads.CrowdHitRequest(dim,road.id,0,1,6f,1f,false,false,(byte)2,5,90,8,1,0,0);
        ServerCrowdCompute.handleClientHit(player,environment);
        if (field(actorType,"aggroPlayerId").getInt(actor)!=-1) throw new AssertionError("environment triggered retaliation");
        long recover = field(actorType,"recoverAt").getLong(actor);
        if (recover != tick.getLong(null)+50) throw new AssertionError("wrong recovery time");
        double proneX = x();
        advance(49,1);
        if (x()!=proneX || field(actorType,"stepSeconds").getDouble(actor)!=0) throw new AssertionError("prone actor moving");
        advance(2,1);
        if (field(actorType,"stepSeconds").getDouble(actor)<=0) throw new AssertionError("actor never got up");
        ServerCrowdCompute.setRagdollMode(server,false);
        if (!hp.isEmpty() || !ServerCrowdCompute.isEnabled()) throw new AssertionError("position-only transition lost");
        ServerCrowdCompute.setRagdollMode(server,true);
        ServerCrowdCompute.setEnabled(server,false,source);
        ServerCrowdCompute.setEnabled(server,true,source);
        if (ServerCrowdCompute.combatActive()) throw new AssertionError("sync restart re-enabled combat");
        ServerCrowdCompute.setEnabled(server,false,source);
        target.discard();
    }

    @SuppressWarnings("unchecked")
    void formation() throws ReflectiveOperationException {
        // The front member has died. The survivor must take exactly one leader step per tick.
        var teamType = Class.forName(ServerCrowdCompute.class.getName()+"$ServerTeam");
        var tc = teamType.getDeclaredConstructor(int[].class,CrowdTeams.Pattern.class,double.class);
        tc.setAccessible(true);
        Object team = tc.newInstance(new int[]{0,1},CrowdTeams.pattern(CrowdTeams.Mode.COLUMN,2),1.4);
        var ac = actorType.getDeclaredConstructor(int.class,double.class,double.class,double.class,float.class,boolean.class);
        ac.setAccessible(true);
        Object survivor = ac.newInstance(1,6.5,90,8.5,(float)(Math.PI/2),true);
        ((Map<Integer,Object>)field(groupType,"actors").get(group)).put(1,survivor);
        ((Map<Integer,Long>)field(groupType,"deadDay").get(group)).put(0,0L);
        ((List<Object>)field(groupType,"teams").get(group)).add(team);
        field(actorType,"team").set(survivor,team);
        field(teamType,"roadProgress").setDouble(team,4);
        ((FormationTrail)field(teamType,"trail").get(team)).reset(6.5,8.5,Math.PI/2);
        advance(10,2);
        double x=field(actorType,"x").getDouble(survivor);
        float speed=field(actorType,"speed").getFloat(survivor);
        if (x < 7.1 || speed < 1) throw new AssertionError("replacement leader fought its own slot: x="+x+" speed="+speed);
    }
}
