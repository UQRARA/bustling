package dev.bustling;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Local collision-shape navigation. No real entities are created or ticked. */
public final class CrowdNavigation {
    private static final Map<String, Group> GROUPS = new HashMap<>();
    private static ClientLevel world;
    private static final List<LayoutBounds> LAYOUT_BOUNDS = new ArrayList<>();
    private static final List<LayoutBounds> ACTIVE_LAYOUTS = new ArrayList<>(), PASSIVE_LAYOUTS = new ArrayList<>();
    private static final Map<CrowdData.Emitter, SablePlots.Frame> PLOT_FRAMES = new IdentityHashMap<>();
    private static long boundsRevision = Long.MIN_VALUE;
    private record LayoutBounds(CrowdData.Emitter row, double minX, double minY, double minZ,
                                double maxX, double maxY, double maxZ) {
        boolean contains(Vec3 player) {
            double margin = row.isLine() ? row.width * .5 : 0;
            double x = player.x, y = player.y, z = player.z;
            return x >= minX - margin && x <= maxX + margin && z >= minZ - margin && z <= maxZ + margin
                    && y >= minY - 3 && y <= maxY + 3 && CrowdBounds.inside(row, x, z, 0);
        }

        boolean reachesActiveArea(Vec3 player) {
            double margin = row.isLine() ? row.width * .5 : 0;
            double x = Math.max(0, Math.max(minX - player.x, player.x - maxX) - margin);
            double z = Math.max(0, Math.max(minZ - player.z, player.z - maxZ) - margin);
            double radius = WorldSystem.activeRadius;
            return x * x + z * z <= radius * radius;
        }
    }
    private static long simulationTick;
    private static int queryBudget, initBudget, queriesLeft, initLeft, passiveInitLeft, sharingGroups=1;
    private static Group geometryGroup;
    private static CrowdData.Emitter domain;
    private static SablePlots.Frame plotFrame;
    private static final Map<Integer, Vec3> PLOT_PLAYERS = new HashMap<>();
    private static final int MAX_QUERIES_PER_TICK=384;
    private static final int TARGETS_PER_TICK = 2048;
    private static int targetsLeft;
    private static final double[] SWEEP = new double[192];
    private static final List<CrowdSampler.Ghost> TICK_TARGETS = new ArrayList<>();
    private static double frameTime;
    private static final CrowdSpacing SPACING = new CrowdSpacing();
    private static final List<CrowdSpacing.Body> NEIGHBORS = new ArrayList<>();
    private static final double[] PRESSURE = new double[2];
    private static final double[] YIELD = new double[2];
    private static final double[] DIRECT_TURN = {0};
    private static final double[] AVOID_TURNS = {0, .45, -.45, .9, -.9, Math.PI / 2, -Math.PI / 2};
    private static final double[] BOUNDARY_TURNS = {0, .38, .9, Math.PI / 2};
    private static final double[] APPROACH_SIDESTEPS = {.24, 0, -.32};
    private record TileKey(int x,int z,long y,long r,long h){}
    private static final Map<TileKey,Boolean> FLAT=new HashMap<>();
    private record ColumnKey(int x, int z, int feet, int top) {}
    private static final Map<ColumnKey, Boolean> OPEN_COLUMNS = new HashMap<>();
    private static final Map<Integer, Dwell> PLAYER_DWELL = new HashMap<>();
    private static int dwellMode;
    private record Dwell(LayoutBounds layout, long revision, long since) {}
    private record Sight(int player, long tick, Vec3 from, Vec3 to, boolean clear) {}
    private static final class Group {
        final Map<Integer, Agent> agents = new HashMap<>();
        final Map<Integer, Long> failedUntil = new HashMap<>();
        final List<CrowdSampler.Ghost> targets = new ArrayList<>();
        final List<CrowdSampler.Ghost> retiring = new ArrayList<>();
        final BitSet delayedArrivals = new BitSet();
        long allocationRevision = Long.MIN_VALUE;
        int sampledCount = -1, seededCount;
        long plannedTick = Long.MIN_VALUE, geometryRevision = Long.MIN_VALUE;
        CrowdData.Emitter geometrySource;
        List<String> groundFilter;
        Set<String> groundIds = Set.of();
        int groundMode;
        double minimumY, maximumY;
        final List<CrowdSampler.Ghost> planned = new ArrayList<>();
        CrowdData.Emitter source; long shapeSignature=Long.MIN_VALUE;
        long seen, queryTick=Long.MIN_VALUE;int queryCount,initializations,activeCount;
        CrowdSampler.Ghost[] output=new CrowdSampler.Ghost[0];
        byte[] priority = new byte[0];
    }
    private static final class Agent {
        double x,y,z,fx,fy,fz,yaw;
        long tick=Long.MIN_VALUE, seen, indexedTick = Long.MIN_VALUE;
        CrowdSpacing.Body body;
        boolean finalSet;
        long nextLook;
        final double[] output=new double[3];
        double[] track, lengths;
        int trackCount,scratchCount;
        double renderX,renderY,renderZ,renderYaw,gait,move,clock=Double.NaN,transitionStart,transitionDuration,fromYaw,toYaw;
        boolean displayed,stepMotion,active,standing,falling,hidden,floating;
        boolean facingPlayer, escapeRunning;
        int retreatPlayer = -1;
        int interactionTarget = -1, interactionMode, approachSide, noticingPlayer = -1;
        double approachSlide;
        Sight sight;
        CrowdPace.Style interactionStyle;
        double runEffort, runBlend, footstepPhase;
        double playerX, playerZ, pursuit, escapeReaction, escapeEffort;
        double fallSpeed,lookFrom,lookTo,lookStart,lookDuration;CrowdSampler.Ghost frozen;
        CrowdFlow.State flow;int turnSide=1;long sideUntil;
        SableObstacles.Bypass bypass;
        int crowdWait;
        double goalX = Double.NaN, goalZ, goalDistance;
        long goalProgressTick;

    }
    private CrowdNavigation(){}
    /** Releases local simulation state when the world system is switched off. */
    public static void clear(){GROUPS.clear();LAYOUT_BOUNDS.clear();boundsRevision=Long.MIN_VALUE;FLAT.clear();OPEN_COLUMNS.clear();CrowdGround.clear();PLAYER_DWELL.clear();dwellMode=0;SPACING.clear();NEIGHBORS.clear();CrowdFlow.clear();CrowdWater.clear();SableObstacles.clear();geometryGroup=null;domain=null;world=null;simulationTick=0;TICK_TARGETS.clear();frameTime=0;}
    public static boolean hasActive(CrowdData.Emitter e){if(!WorldSystem.enabled)return false;Group g=GROUPS.get(e.dim+":"+e.id);return g!=null&&g.activeCount>0;}
    public static boolean isActive(CrowdData.Emitter e,int index){
        if(!WorldSystem.enabled)return false;Group g=GROUPS.get(e.dim+":"+e.id);Agent a=g==null?null:g.agents.get(index);
        return a != null && a.active && (e.subLevel != null || WorldSystem.active(a.renderX, a.renderY, a.renderZ));
    }
    static boolean activeAnimation(double x, double y, double z, CrowdData.Emitter emitter, CrowdSampler.Ghost ghost) {
        return emitter.subLevel == null ? WorldSystem.active(x, y, z) : isActive(emitter, ghost.idx());
    }
    static boolean grounded(CrowdData.Emitter emitter, int index) {
        Group group = GROUPS.get(emitter.dim + ":" + emitter.id);
        Agent actor = group == null ? null : group.agents.get(index);
        return actor == null || !actor.falling;
    }

    private static void beginTick(ClientLevel level) {
        if (world != level) {
            clear();
            world = level;
        }
        // Server time packets can update the world's clock between planning and rendering.
        long tick = ++simulationTick;
        queryBudget = MAX_QUERIES_PER_TICK * WorldSystem.navigationBudget;
        initBudget = 32 * WorldSystem.navigationBudget;
        queriesLeft = queryBudget;
        initLeft = initBudget;
        passiveInitLeft = 2;
        targetsLeft = TARGETS_PER_TICK;
        FLAT.clear();
        OPEN_COLUMNS.clear();
        CrowdGround.clear();
        SableObstacles.begin(level);
        SPACING.clear();
        NEIGHBORS.clear();
        for (Group group : GROUPS.values()) {
            if (tick - group.seen > 2 || group.source == null || !group.source.enabled) continue;
            for (Agent actor : group.agents.values()) {
                if (actor.hidden || tick - actor.seen > 2) continue;
                if (actor.active) display(actor, tick / 20.0);
                registerBody(actor);
            }
        }
        if (tick % 100 == 0) {
            GROUPS.values().removeIf(group -> tick - group.seen > 200);
            for (Group group : GROUPS.values()) group.agents.values().removeIf(actor -> tick - actor.seen > 200);
        }
    }

    private static void updateDwell(long tick) {
        int mode = WorldSystem.activeEnabled && WorldSystem.avoidPlayers ? Integer.signum(WorldSystem.playerRadius) : 0;
        if (dwellMode != mode) PLAYER_DWELL.clear();
        dwellMode = mode;
        if (mode == 0) return;
        for (Player player : world.players()) {
            var old = PLAYER_DWELL.get(player.getId());
            if (old != null && old.revision == boundsRevision && containsPlayer(old.layout, player)) continue;
            LayoutBounds match = null;
            for (var layout : LAYOUT_BOUNDS) {
                if (!containsPlayer(layout, player)) continue;
                if (match == null) match = layout;
                if (old != null && groupKey(old.layout.row).equals(groupKey(layout.row))) {
                    match = layout;
                    break;
                }
            }
            if (match == null) PLAYER_DWELL.remove(player.getId());
            else PLAYER_DWELL.put(player.getId(), new Dwell(match, boundsRevision,
                    old != null && groupKey(old.layout.row).equals(groupKey(match.row)) ? old.since : tick));
        }
        if (tick % 100 == 0) PLAYER_DWELL.keySet().removeIf(id -> !(world.getEntity(id) instanceof Player));
    }

    private static boolean containsPlayer(LayoutBounds layout, Player player) {
        var frame = PLOT_FRAMES.get(layout.row);
        if (layout.row.subLevel != null && frame == null) return false;
        return layout.contains(frame == null ? player.position() : frame.toPlot(player.position()));
    }

    private static Vec3 playerPosition(Player player) {
        if (plotFrame == null) return player.position();
        return PLOT_PLAYERS.computeIfAbsent(player.getId(), ignored -> plotFrame.toPlot(player.position()));
    }

    static double dwellProgress(Minecraft mc) {
        if (mc.level != world || mc.player == null || !WorldSystem.enabled || !WorldSystem.activeEnabled
                || !WorldSystem.avoidPlayers || dwellMode == 0 || dwellMode != Integer.signum(WorldSystem.playerRadius)) return -1;
        var dwell = PLAYER_DWELL.get(mc.player.getId());
        if (dwell == null) return -1;
        long age = simulationTick - dwell.since;
        int duration = PlayerApproach.dwellTicks(dwellMode);
        return age > duration + 26 ? -1 : Math.min(1, age / (double)duration);
    }
    private static String groupKey(CrowdData.Emitter emitter) {
        return emitter.dim + ":" + emitter.id;
    }

    private static Group group(CrowdData.Emitter emitter) {
        return GROUPS.computeIfAbsent(groupKey(emitter), ignored -> new Group());
    }
    private static boolean loaded(double x,double z,double r,double y){
        return loaded(x - r, z - r, x + r, z + r, y);
    }
    private static boolean loaded(double minX, double minZ, double maxX, double maxZ, double y) {
        return world.hasChunkAt(BlockPos.containing(minX, y, minZ)) && world.hasChunkAt(BlockPos.containing(maxX, y, maxZ))
            && world.hasChunkAt(BlockPos.containing(minX, y, maxZ)) && world.hasChunkAt(BlockPos.containing(maxX, y, minZ));
    }
    private static int remainingQueries(){
        if(geometryGroup==null)return queriesLeft;
        if(geometryGroup.queryTick!=simulationTick){geometryGroup.queryTick=simulationTick;geometryGroup.queryCount=0;geometryGroup.initializations=0;}
        return Math.min(queriesLeft,Math.max(0,Math.max(8,queryBudget/sharingGroups)-geometryGroup.queryCount));
    }
    private static Iterable<VoxelShape> query(AABB box){
        if(remainingQueries()<=0)return null;
        queriesLeft--;if(geometryGroup!=null)geometryGroup.queryCount++;return world.getBlockCollisions(null,box);
    }
    private static boolean covered(List<AABB> surfaces,double loX,double loZ,double hiX,double hiZ){
        List<Double> xs=new ArrayList<>();xs.add(loX);xs.add(hiX);
        for(AABB b:surfaces){if(b.minX>loX&&b.minX<hiX)xs.add(b.minX);if(b.maxX>loX&&b.maxX<hiX)xs.add(b.maxX);}
        Collections.sort(xs);
        for(int i=1;i<xs.size();i++){
            double left=xs.get(i-1),right=xs.get(i);if(right-left<1e-9)continue;double x=(left+right)*.5;
            List<AABB> bands=new ArrayList<>();for(AABB b:surfaces)if(b.minX<=x&&b.maxX>=x)bands.add(b);
            bands.sort(Comparator.comparingDouble(b->b.minZ));double end=loZ;
            for(AABB b:bands){if(b.maxZ<=end)continue;if(b.minZ>end+1e-8)break;end=Math.max(end,b.maxZ);}
            if(end<hiZ-1e-8)return false;
        }return true;
    }
    private static boolean openColumn(int x, int z, int feet, int top) {
        ColumnKey key = new ColumnKey(x, z, feet, top);
        Boolean cached = OPEN_COLUMNS.get(key);
        if (cached != null) return cached;
        var pos = new BlockPos.MutableBlockPos(x, feet - 1, z);
        if (!world.hasChunkAt(pos)) {
            OPEN_COLUMNS.put(key, false);
            return false;
        }
        var support = world.getBlockState(pos);
        boolean safe = !support.getBlock().hasDynamicShape() && support.isCollisionShapeFullBlock(world, pos);
        for (int y = feet; safe && y <= top; y++) {
            var state = world.getBlockState(pos.setY(y));
            safe = state.is(Blocks.AIR) || state.is(Blocks.CAVE_AIR) || state.is(Blocks.VOID_AIR);
        }
        OPEN_COLUMNS.put(key, safe);
        return safe;
    }

    private static boolean openTile(int x, int z, double y, double radius, double height) {
        int feet = (int)Math.floor(y);
        if (y != feet) return false;
        // Include the same adjacent cells a vanilla collision query can consult for oversized shapes.
        int margin = (int)Math.ceil(radius) + 1;
        int top = (int)Math.floor(y + height) + 1;
        for (int ix = x - margin; ix <= x + margin; ix++) {
            for (int iz = z - margin; iz <= z + margin; iz++) {
                if (!openColumn(ix, iz, feet, top)) return false;
            }
        }
        return true;
    }

    private static boolean tile(int x,int z,double y,double r,double h,boolean create){
        TileKey key=new TileKey(x,z,Double.doubleToLongBits(y),Double.doubleToLongBits(r),Double.doubleToLongBits(h));
        Boolean known=FLAT.get(key);if(known!=null)return known;
        if (!create) return false;
        if (openTile(x, z, y, r, h)) {
            FLAT.put(key, true);
            return true;
        }
        if(remainingQueries()<2||!loaded(x+.5,z+.5,r+.5,y))return false;
        double lx=x-r,lz=z-r,hx=x+1+r,hz=z+1+r;
        Iterable<VoxelShape> body=query(new AABB(lx,y+.025,lz,hx,y+h,hz));if(body==null)return false;
        if(body.iterator().hasNext()){FLAT.put(key,false);return false;}
        Iterable<VoxelShape> support=query(new AABB(lx,y-.03,lz,hx,y+.001,hz));if(support==null)return false;
        List<AABB> faces=new ArrayList<>();for(VoxelShape shape:support)for(AABB b:shape.toAabbs())if(Math.abs(b.maxY-y)<1e-7)faces.add(b);
        boolean safe=covered(faces,lx,lz,hx,hz);FLAT.put(key,safe);return safe;
    }
    private static boolean flat(double x,double y,double z,double tx,double tz,double r,double h,boolean create){
        int lx=(int)Math.floor(Math.min(x,tx)),hx=(int)Math.floor(Math.max(x,tx)),lz=(int)Math.floor(Math.min(z,tz)),hz=(int)Math.floor(Math.max(z,tz));
        if(hx-lx>3||hz-lz>3)return false;
        for(int ix=lx;ix<=hx;ix++)for(int iz=lz;iz<=hz;iz++)if(!tile(ix,iz,y,r,h,create))return false;
        return true;
    }
    private static boolean corridor(double x,double y,double z,double tx,double tz,double r,double h){
        if(flat(x,y,z,tx,tz,r,h,false))return true;
        if(!loaded(x,z,r,y)||!loaded(tx,tz,r,y))return false;
        Iterable<VoxelShape> shapes=query(new AABB(Math.min(x,tx)-r,y+.025,Math.min(z,tz)-r,Math.max(x,tx)+r,y+h,Math.max(z,tz)+r));
        return shapes!=null&&!shapes.iterator().hasNext();
    }
    private static boolean clear(double x,double y,double z,double r,double h){
        return corridor(x,y,z,x,z,r,h);
    }

    private static AABB bodyBox(double x, double y, double z, double radius, double height) {
        return new AABB(x - radius, y + .025, z - radius, x + radius, y + height, z + radius);
    }

    private static UUID ownStructure() { return domain == null ? null : domain.subLevel; }

    private static boolean blockedBySable(double x, double y, double z, double nx, double ny, double nz,
                                          double radius, double height) {
        return SableObstacles.enabled() && SableObstacles.blocks(ownStructure(), plotFrame,
                bodyBox(x, y, z, radius, height), nx - x, ny - y, nz - z);
    }

    private static boolean canSteer(double x, double y, double z, double radius, double height) {
        return WorldSystem.avoidBlocks || SableObstacles.enabled() && SableObstacles.nearby(ownStructure(), plotFrame,
                bodyBox(x, y, z, radius, height).inflate(1));
    }
    private static double landFloor(double x,double y,double z,double r,double h,boolean ground,double climb){
        if(domain!=null&&!CrowdBounds.inside(domain,x,z,r))return Double.NaN;
        if(!ground)return clear(x,y,z,r,h)?y:Double.NaN;
        if(!loaded(x,z,r,y))return Double.NaN;
        if(flat(x,y,z,x,z,r,h,false))return y;
        double best=Double.NEGATIVE_INFINITY;
        double drop=Math.max(1,climb);
        AABB probe=new AABB(x-r,y-drop-.05,z-r,x+r,y+climb+.01,z+r);
        Iterable<VoxelShape> shapes=query(probe);if(shapes==null)return Double.NaN;
        for(VoxelShape shape:shapes)for(AABB b:shape.toAabbs()){
            if(b.maxY<=y+climb+.001 && b.maxY>=y-drop-.001 && b.maxX>x-r && b.minX<x+r && b.maxZ>z-r && b.minZ<z+r)
                best=Math.max(best,b.maxY);
        }
        return Double.isFinite(best)&&clear(x,best,z,r,h)?best:Double.NaN;
    }
    private static boolean hasGroundFilter(CrowdData.Emitter emitter) {
        return emitter != null && emitter.groundBlocks != null && !emitter.groundBlocks.isEmpty();
    }

    private static boolean groundAllowed(CrowdData.Emitter emitter, double x, double y, double z, double radius, boolean swimming) {
        if (!hasGroundFilter(emitter)) return true;
        return CrowdGround.allowed(world, geometryGroup.groundIds, emitter.groundMode == 1, x, y, z, radius, swimming);
    }

    private static double spawnReference(double x, double y, double z) {
        return domain == null || domain.isLine() || domain.polygon == null || domain.polygon.isEmpty()
                ? y : LayoutSurface.height(domain, x, z);
    }

    private static double polygonFloor(double x, double y, double z, double radius, double height) {
        if (domain == null || domain.isLine() || domain.polygon == null || domain.polygon.isEmpty()
                || geometryGroup.maximumY - geometryGroup.minimumY < 1 || !loaded(x, z, radius, y)) return Double.NaN;
        double bottom = Math.max(Math.min(geometryGroup.minimumY, y) - 1, y - 16);
        double top = Math.min(Math.max(geometryGroup.maximumY, y) + 1, y + 16);
        var blocks = query(new AABB(x - radius, bottom - .01, z - radius, x + radius, top + .01, z + radius));
        if (blocks == null) return Double.NaN;
        var heights = new TreeSet<Double>(Comparator.comparingDouble((Double floor) -> Math.abs(floor - y))
                .thenComparingDouble(Double::doubleValue));
        for (var block : blocks) for (var box : block.toAabbs()) {
            if (box.maxY >= bottom && box.maxY <= top) heights.add(box.maxY);
        }
        for (double floor : heights) {
            if (groundAllowed(domain, x, floor, z, radius, false) && clear(x, floor, z, radius, height)) return floor;
            if (remainingQueries() == 0) break;
        }
        return Double.NaN;
    }

    private static double spawnHeight(double x, double y, double z, double radius, double height,
                                      boolean ground, boolean active) {
        if (!CrowdBounds.inside(domain, x, z, radius)) return Double.NaN;
        y = spawnReference(x, y, z);
        ground |= hasGroundFilter(domain);
        double surface = CrowdWater.surface(world, x, y, z);
        if (!Double.isFinite(surface)) {
            double floor = ground && flat(x, y, z, x, z, radius, height, true)
                    ? y : landFloor(x, y, z, radius, height, ground, 1);
            if (ground && (!Double.isFinite(floor) || !groundAllowed(domain, x, floor, z, radius, false))) {
                floor = polygonFloor(x, y, z, radius, height);
            }
            return Double.isFinite(floor) && groundAllowed(domain, x, floor, z, radius, false)
                    && !blockedBySable(x, floor, z, x, floor, z, radius, height) ? floor : Double.NaN;
        }
        double feet = CrowdWater.floatingFeet(world, x, z, surface, height);
        if (!groundAllowed(domain, x, feet, z, radius, true)) return Double.NaN;
        double startingY = active && !hasGroundFilter(domain) ? Math.min(y, feet) : feet;
        if (clear(x, startingY, z, radius, height) && !blockedBySable(x, startingY, z, x, startingY, z, radius, height)) return startingY;
        return clear(x, feet, z, radius, height) && !blockedBySable(x, feet, z, x, feet, z, radius, height) ? feet : Double.NaN;
    }
    private static void append(Agent a,double x,double y,double z){if(a==null)return;int i=a.scratchCount++*3;SWEEP[i]=x;SWEEP[i+1]=y;SWEEP[i+2]=z;}
    private static boolean vertical(double x,double y,double z,double ny,double r,double h){
        Iterable<VoxelShape> shapes=query(new AABB(x-r,Math.min(y,ny)+.025,z-r,x+r,Math.max(y,ny)+h,z+r));
        return shapes!=null&&!shapes.iterator().hasNext();
    }

    private record LandSweep(List<AABB> boxes, double radius, double height) {
        static LandSweep load(double x, double y, double z, double tx, double tz, double radius, double height,
                              double climb, int steps) {
            double minX = Math.min(x, tx) - radius, minZ = Math.min(z, tz) - radius;
            double maxX = Math.max(x, tx) + radius, maxZ = Math.max(z, tz) + radius;
            if (!loaded(minX, minZ, maxX, maxZ, y)) return null;
            double minY = y - steps * Math.max(1, climb) - .05, maxY = y + steps * climb + height;
            var bounds = new AABB(minX, minY, minZ, maxX, maxY, maxZ);
            Iterable<VoxelShape> shapes = query(bounds);
            if (shapes == null) return null;
            List<AABB> boxes = new ArrayList<>();
            for (VoxelShape shape : shapes) boxes.addAll(shape.toAabbs());
            return new LandSweep(boxes, radius, height);
        }

        double floor(double x, double y, double z, double climb) {
            double low = y - Math.max(1, climb) - .001, high = y + climb + .001;
            double top = Double.NEGATIVE_INFINITY;
            for (AABB box : boxes) {
                if (box.maxY >= low && box.maxY <= high && box.maxY > top
                        && box.maxX > x - radius && box.minX < x + radius
                        && box.maxZ > z - radius && box.minZ < z + radius) top = box.maxY;
            }
            return top;
        }

        boolean clear(double x, double z, double tx, double tz, double bottom, double top) {
            // Sweep the center against each expanded collision box, avoiding false hits at diagonal corners.
            for (AABB box : boxes) {
                if (box.maxY <= bottom + .025 || box.minY >= top + height) continue;
                double minX = box.minX - radius + 1e-7, maxX = box.maxX + radius - 1e-7;
                double minZ = box.minZ - radius + 1e-7, maxZ = box.maxZ + radius - 1e-7;
                if (PlannerDashes.clip(x, z, tx, tz, minX, minZ, maxX, maxZ) != null) return false;
            }
            return true;
        }
    }

    /** Produces a collision-checked continuous trajectory, including vertical step phases. */
    private static double trace(double x,double y,double z,double tx,double tz,double r,double h,boolean ground,Agent capture){
        SableObstacles.startSweep();
        ground |= hasGroundFilter(domain);
        if(capture!=null)capture.scratchCount=0;
        int steps=Math.max(1,(int)Math.ceil(Math.hypot(tx-x,tz-z)/.10));if(steps>24)return Double.NaN;
        double ox=x,oz=z;append(capture,x,y,z);
        double water = CrowdWater.surface(world, x, y, z);
        if(ground && !Double.isFinite(water) && !Double.isFinite(CrowdWater.surface(world,tx,y,tz))
                && (domain==null||CrowdBounds.segment(domain,x,z,tx,tz,r)) && flat(x,y,z,tx,tz,r,h,true)){
            if (hasGroundFilter(domain)) {
                for (int i = 1; i <= steps; i++) {
                    double fraction = (double)i / steps;
                    if (!groundAllowed(domain, x + (tx - x) * fraction, y, z + (tz - z) * fraction, r, false)) {
                        return Double.NaN;
                    }
                }
            }
            if (blockedBySable(x, y, z, tx, y, tz, r, h)) return Double.NaN;
            append(capture,tx,y,tz);return y;
        }
        double climb = DiffuserData.climb(domain);
        LandSweep land = null;
        for(int i=1;i<=steps;i++){
            double nx=ox+(tx-ox)*i/steps,nz=oz+(tz-oz)*i/steps;
            if(domain!=null&&!CrowdBounds.segment(domain,x,z,nx,nz,r))return Double.NaN;
            double nextWater = CrowdWater.surface(world, nx, y, nz);
            boolean dry = ground && !Double.isFinite(water) && !Double.isFinite(nextWater);
            double ny;
            if (dry) {
                if (land == null) land = LandSweep.load(x, y, z, tx, tz, r, h, climb, steps - i + 1);
                if (land == null) return Double.NaN;
                ny = land.floor(nx, y, nz, climb);
                if (!Double.isFinite(ny)) return Double.NaN;
                double horizontalY = Math.max(y, ny);
                if (!land.clear(x, z, nx, nz, horizontalY, horizontalY)) return Double.NaN;
                if (ny > y && !land.clear(x, z, x, z, y, ny)
                        || ny < y && !land.clear(nx, nz, nx, nz, ny, y)) return Double.NaN;
            } else if (Double.isFinite(nextWater)) {
                ny = CrowdWater.floatingFeet(world, nx, nz, nextWater, h);
                if (!clear(nx, ny, nz, r, h)) return Double.NaN;
            } else {
                double reference = Double.isFinite(water) ? Math.max(y, water) : y;
                ny = landFloor(nx, reference, nz, r, h, ground, climb);
                if (!Double.isFinite(ny)) return Double.NaN;
            }
            if (!dry) land = null;
            if (!groundAllowed(domain, nx, ny, nz, r, Double.isFinite(nextWater))) return Double.NaN;
            double upper = Math.max(y, ny);
            if (ny > y && blockedBySable(x, y, z, x, ny, z, r, h)
                    || blockedBySable(x, upper, z, nx, upper, nz, r, h)
                    || ny < y && blockedBySable(nx, y, nz, nx, ny, nz, r, h)) return Double.NaN;
            if(Math.abs(ny-y)>1e-6){
                if(!dry && (!vertical(ny>y?x:nx,y,ny>y?z:nz,ny,r,h)||!corridor(x,Math.max(y,ny),z,nx,nz,r,h)))return Double.NaN;
                if(ny>y)append(capture,x,ny,z);else append(capture,nx,y,nz);
            }
            append(capture,nx,ny,nz);x=nx;y=ny;z=nz;water=nextWater;
        }return y;
    }
    private static double radius(CrowdSampler.Ghost g){return Math.max(.18,Math.min(1.2,.30*g.size()/1.875));}
    private static double height(CrowdSampler.Ghost g){return Math.max(.4,Math.min(6,g.size()));}
    private static Agent agent(Group group,CrowdSampler.Ghost ghost,boolean ground,boolean active){
        Agent a=group.agents.get(ghost.idx());
        if(a!=null)return a;
        boolean delayed = group.delayedArrivals.get(ghost.idx());
        long now=simulationTick;
        remainingQueries(); // Initialize the group's per-tick counters before checking the spawn quota.
        if(group.failedUntil.getOrDefault(ghost.idx(),Long.MIN_VALUE)>now || initLeft<=0 || (!active&&passiveInitLeft<=0) || group.initializations>=Math.max(1,initBudget/sharingGroups))return null;
        if (delayed && !CrowdPresence.outsideSpawnView(ghost.x(), ghost.y(), ghost.z(), ghost.size(), plotFrame)) return null;
        initLeft--;if(!active)passiveInitLeft--;group.initializations++;
        double r=radius(ghost),h=height(ghost);
        double[] projected=CrowdBounds.project(domain,ghost.x(),ghost.z(),r);
        if(projected==null){group.failedUntil.put(ghost.idx(),now+40);return null;}
        double x=projected[0],z=projected[1],y=spawnHeight(x,ghost.y(),z,r,h,ground,active);
        var body = new CrowdSpacing.Body(((long)domain.id.hashCode() << 32) ^ ghost.idx());
        body.radius = r;
        body.height = h;
        if (Double.isFinite(y) && (!outsideAttractionRing(x, y, z) || !SPACING.canPlace(body, x, y, z, NEIGHBORS))) y = Double.NaN;
        if (!Double.isFinite(y)) {
            // Give new actors a free slot without relaxing their area's swept body checks.
            int rings = active ? 5 : 2;
            double increment = Math.max(.35, r);
            double phase = ghost.idx() * 2.3999632297;
            boolean viewLimited = false;
            outer: for (int ring = 1; ring <= rings; ring++) {
                for (int j = 0; j < 8; j++) {
                    double angle = phase + j * Math.PI / 4;
                    double xx = x + ring * increment * Math.cos(angle);
                    double zz = z + ring * increment * Math.sin(angle);
                    if (!outsideAttractionRing(xx, ghost.y(), zz) || !SPACING.canPlace(body, xx, ghost.y(), zz, NEIGHBORS)) continue;
                    double yy = spawnHeight(xx, ghost.y(), zz, r, h, ground, active);
                    if (Double.isFinite(yy) && outsideAttractionRing(xx, yy, zz) && SPACING.canPlace(body, xx, yy, zz, NEIGHBORS)) {
                        if (delayed && !CrowdPresence.outsideSpawnView(xx, yy, zz, ghost.size(), plotFrame)) {
                            viewLimited = true;
                            if (remainingQueries() == 0) break outer;
                            continue;
                        }
                        x=xx;z=zz;y=yy;
                        break outer;
                    }
                    if (remainingQueries() == 0) break outer;
                }
            }
            if (!Double.isFinite(y) && viewLimited) return null;
        }
        if(!Double.isFinite(y)){
            group.failedUntil.put(ghost.idx(),now+(remainingQueries()==0?2:active?8:40)+(ghost.idx()&7));
            return null;
        }
        if (delayed && !CrowdPresence.outsideSpawnView(x, y, z, ghost.size(), plotFrame)) return null;
        group.delayedArrivals.clear(ghost.idx());
        group.failedUntil.remove(ghost.idx());
        a=new Agent();
        a.body = body;
        a.interactionStyle = CrowdPace.style(ghost.idx());
        a.floating = Double.isFinite(CrowdWater.surface(world, x, y, z));
        a.x=x;a.y=y;a.z=z;a.yaw=ghost.yaw();a.flow=CrowdFlow.create(domain,ghost.idx());CrowdFlow.attach(domain,a.flow,x,z);a.yaw=a.flow.heading;a.turnSide=(ghost.idx()&1)==0?1:-1;group.agents.put(ghost.idx(),a);return a;
    }
    /** Plans movement once per client game tick. The renderer only interpolates these trajectories. */
    static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!WorldSystem.enabled || mc.level == null || mc.player == null
                || mc.isPaused() || !mc.level.tickRateManager().runsNormally()) return;
        beginTick(mc.level);
        long tick = simulationTick;
        double time = tick / 20.0;
        Vec3 camera = mc.gameRenderer.getMainCamera().isInitialized()
                ? mc.gameRenderer.getMainCamera().getPosition() : mc.player.getEyePosition();
        refreshBounds(mc.level);
        PLOT_FRAMES.clear();
        for (var bounds : LAYOUT_BOUNDS) {
            var frame = SablePlots.frame(world, bounds.row, false);
            if (frame != null) PLOT_FRAMES.put(bounds.row, frame);
        }
        updateDwell(tick);
        int groups = LAYOUT_BOUNDS.size();
        int first = groups == 0 ? 0 : Math.floorMod(tick, groups);
        ACTIVE_LAYOUTS.clear();
        PASSIVE_LAYOUTS.clear();
        for (int i = 0; i < groups; i++) {
            LayoutBounds bounds = LAYOUT_BOUNDS.get((first + i) % groups);
            var frame = PLOT_FRAMES.get(bounds.row);
            if (bounds.row.subLevel != null && frame == null || !inRange(bounds, frame == null ? camera : frame.toPlot(camera))) continue;
            boolean active = WorldSystem.activeEnabled && bounds.reachesActiveArea(frame == null ? mc.player.position() : frame.toPlot(mc.player.position()));
            (active ? ACTIVE_LAYOUTS : PASSIVE_LAYOUTS).add(bounds);
        }
        // Passive layouts may initialize actors with leftover queries, but do not take an active share.
        sharingGroups = Math.max(1, ACTIVE_LAYOUTS.size());
        try {
            for (var layout : ACTIVE_LAYOUTS) planLayout(layout.row, camera, tick, time);
            for (var layout : PASSIVE_LAYOUTS) planLayout(layout.row, camera, tick, time);
        } finally {
            ACTIVE_LAYOUTS.clear();
            PASSIVE_LAYOUTS.clear();
            TICK_TARGETS.clear();
            geometryGroup = null;
            domain = null;
            plotFrame = null;
            PLOT_PLAYERS.clear();
            PLOT_FRAMES.clear();
        }
    }

    private static void planLayout(CrowdData.Emitter emitter, Vec3 camera, long tick, double time) {
        Group group = group(emitter);
        if (group.plannedTick == tick) return;
        group.plannedTick = tick;
        group.planned.clear();
        prepareGeometry(group, emitter);
        group.seen = tick;
        plotFrame = PLOT_FRAMES.get(emitter);
        PLOT_PLAYERS.clear();
        TICK_TARGETS.clear();
        collect(emitter, group, plotFrame == null ? camera : plotFrame.toPlot(camera), TICK_TARGETS);
        if (!TICK_TARGETS.isEmpty()) plan(emitter, group, time, TICK_TARGETS);
        group.planned.addAll(TICK_TARGETS);
    }

    static void beginFrame(float partial) {
        frameTime = (simulationTick + Math.clamp((double)partial, 0, 1)) / 20.0;
    }

    public static void sample(CrowdData.Emitter emitter, double rendererTime, List<CrowdSampler.Ghost> out) {
        if (!WorldSystem.enabled || world != Minecraft.getInstance().level || world == null) return;
        Group group = GROUPS.get(groupKey(emitter));
        if (group != null && group.source == emitter && group.plannedTick == simulationTick) {
            out.addAll(group.planned);
        }
    }

    private static void prepareGeometry(Group group, CrowdData.Emitter emitter) {
        long revision = WorldSystem.allocationRevision();
        if (group.geometryRevision == revision && group.geometrySource == emitter) return;
        group.geometryRevision = revision;
        group.geometrySource = emitter;
        long signature = CrowdFlow.signature(emitter);
        if (group.shapeSignature != signature || !Objects.equals(group.groundFilter, emitter.groundBlocks)
                || group.groundMode != emitter.groundMode) {
            group.targets.clear();
            group.retiring.clear();
            group.delayedArrivals.clear();
            group.agents.clear();
            group.failedUntil.clear();
            group.sampledCount = -1;
            group.seededCount = 0;
            group.shapeSignature = signature;
            group.groundFilter = emitter.groundBlocks == null ? null : new ArrayList<>(emitter.groundBlocks);
            group.groundIds = group.groundFilter == null ? Set.of() : new HashSet<>(group.groundFilter);
            group.groundMode = emitter.groundMode;
            group.minimumY = Math.min(emitter.a[1], emitter.b[1]);
            group.maximumY = Math.max(emitter.a[1], emitter.b[1]);
            if (emitter.polygon != null) {
                for (var node : emitter.polygon) {
                    group.minimumY = Math.min(group.minimumY, node[1]);
                    group.maximumY = Math.max(group.maximumY, node[1]);
                }
            }
        }
        CrowdFlow.prepare(emitter);
    }

    private static void refreshBounds(ClientLevel level) {
        long revision = WorldSystem.allocationRevision();
        if (boundsRevision == revision) return;
        boundsRevision = revision;
        LAYOUT_BOUNDS.clear();
        String dimension = level.dimension().location().toString();
        for (var row : CrowdData.EMITTERS) {
            if (row == null || !row.enabled || row.count <= 0 || NodeGeometry.openBoundary(row)
                    || row.dim != null && !row.dim.isBlank() && !dimension.equals(row.dim)) continue;
            if (row.isLine() && (row.path == null || row.path.size() < 2)) continue;
            if (row.subLevel != null && !DiffuserData.isDiffuser(row)) continue;
            if (row.subLevel == null && !SablePlots.validSpace(level, row, null)) continue;
            if (DiffuserData.isDiffuser(row)) {
                double x = row.a[0], y = row.a[1], z = row.a[2], r = row.diffuserRadius;
                LAYOUT_BOUNDS.add(new LayoutBounds(row, x - r, y, z - r, x + r, y, z + r));
            } else {
                double minX = Math.min(row.a[0], row.b[0]), maxX = Math.max(row.a[0], row.b[0]);
                double minY = Math.min(row.a[1], row.b[1]), maxY = Math.max(row.a[1], row.b[1]);
                double minZ = Math.min(row.a[2], row.b[2]), maxZ = Math.max(row.a[2], row.b[2]);
                var points = row.isLine() ? row.path : row.polygon;
                if (points != null) {
                    for (var point : points) {
                        minX = Math.min(minX, point[0]);
                        maxX = Math.max(maxX, point[0]);
                        minY = Math.min(minY, point[1]);
                        maxY = Math.max(maxY, point[1]);
                        minZ = Math.min(minZ, point[2]);
                        maxZ = Math.max(maxZ, point[2]);
                    }
                }
                LAYOUT_BOUNDS.add(new LayoutBounds(row, minX, minY, minZ, maxX, maxY, maxZ));
            }
        }
    }

    private static double drawDistance(CrowdData.Emitter emitter) {
        return emitter.maxDist > 0 ? Math.min(160, emitter.maxDist) : 64;
    }

    private static boolean inRange(LayoutBounds bounds, Vec3 camera) {
        var emitter = bounds.row;
        double pad = Math.max(2, Math.max(emitter.width, emitter.spread)) + WorldSystem.playerInfluenceRadius() + 2;
        double x = Math.max(0, Math.max(bounds.minX - camera.x, camera.x - bounds.maxX) - pad);
        double z = Math.max(0, Math.max(bounds.minZ - camera.z, camera.z - bounds.maxZ) - pad);
        double draw = drawDistance(emitter);
        return x * x + z * z <= draw * draw;
    }

    private static void collect(CrowdData.Emitter e, Group group, Vec3 camera, List<CrowdSampler.Ghost> out) {
        int count = WorldSystem.count(e);
        double distance = drawDistance(e);
        long revision = WorldSystem.allocationRevision();
        boolean environmental = WorldSystem.environmentEnabled && group.allocationRevision == revision && group.source == e;
        if (!environmental) {
            group.delayedArrivals.clear();
            for (CrowdSampler.Ghost target : group.retiring) {
                if (target.idx() >= count) removeActor(group, target.idx());
            }
            group.retiring.clear();
        }
        group.allocationRevision = revision;
        group.source=e;
        if (!group.targets.isEmpty()) {
            CrowdSampler.Ghost first = group.targets.getFirst();
            if (first.alpha() != (float)e.alpha || first.color() != e.color) {
                group.targets.clear();
                group.retiring.clear();
                group.delayedArrivals.clear();
                group.sampledCount = -1;
                group.seededCount = 0;
            }
        }
        if (count < group.sampledCount) {
            group.delayedArrivals.clear(count, group.sampledCount);
            int end = group.targets.size();
            while (end > 0 && group.targets.get(end - 1).idx() >= count) end--;
            for (int i = end; i < group.targets.size(); i++) {
                CrowdSampler.Ghost candidate = group.targets.get(i);
                if (environmental && CrowdPresence.keep(e, candidate.idx())) group.retiring.add(candidate);
                else removeActor(group, candidate.idx());
            }
            group.targets.subList(end, group.targets.size()).clear();
            group.seededCount = Math.min(group.seededCount, count);
        } else if (count > group.sampledCount) {
            if (environmental && group.sampledCount >= 0) {
                group.delayedArrivals.set(group.sampledCount, count);
            }
            for (CrowdSampler.Ghost target : group.retiring) {
                if (target.idx() < count) group.delayedArrivals.clear(target.idx());
            }
            group.retiring.removeIf(target -> target.idx() < count);
        }
        double radius = Math.max(.18, Math.min(1.2, .30 * e.size / 1.875));
        int end = Math.min(count, group.seededCount + Math.min(targetsLeft, 512));
        while (group.seededCount < end) {
            int index = group.seededCount++;
            targetsLeft--;
            double[] seed = CrowdFlow.spawn(e, index, radius);
            if (seed != null) {
                double y = e.isLine() ? seed[1] : LayoutSurface.height(e, seed[0], seed[2]);
                group.targets.add(new CrowdSampler.Ghost(seed[0], y, seed[2], 0, (float)e.alpha,
                        (float)e.size, e.color, index, 0, 0));
            }
        }
        group.sampledCount = count;
        group.retiring.removeIf(target -> {
            if (CrowdPresence.keep(e, target.idx())) return false;
            removeActor(group, target.idx());
            return true;
        });
        for(CrowdSampler.Ghost target:group.targets){Agent existing=group.agents.get(target.idx());double x=existing==null?target.x():existing.renderX,z=existing==null?target.z():existing.renderZ;double view=distance+8;if((x-camera.x)*(x-camera.x)+(z-camera.z)*(z-camera.z)<=view*view)out.add(target);}
        out.addAll(group.retiring);
    }
    private static void removeActor(Group group, int index) {
        group.agents.remove(index);
        group.failedUntil.remove(index);
    }

    private static void discardActor(Group group, int index, Agent actor, long tick) {
        SPACING.remove(actor.body);
        group.agents.remove(index);
        group.failedUntil.put(index, tick + 20 + (index & 7));
    }
    /** Revalidates support independently of horizontal walking; no stale height survives block removal. */
    private static boolean settle(Agent a,double radius,double height,boolean ground,double time,double dt){
        ground |= hasGroundFilter(domain);
        double water = CrowdWater.surface(world, a.x, a.y, a.z);
        a.floating = Double.isFinite(water);
        if (a.floating) {
            a.falling = false;
            a.fallSpeed = 0;
            double feet = CrowdWater.floatingFeet(world, a.x, a.z, water, height);
            if (!clear(a.x, a.y, a.z, radius, height)) {
                if (remainingQueries() > 0) a.hidden = true;
                return false;
            }
            a.hidden = false;
            if (Math.abs(feet - a.y) < .001) return true;
            double nextY = a.y + Math.clamp(feet - a.y, -CrowdWater.RISE_SPEED * dt, CrowdWater.RISE_SPEED * dt);
            if (!vertical(a.x, a.y, a.z, nextY, radius, height)
                    || blockedBySable(a.x, a.y, a.z, a.x, nextY, a.z, radius, height)) return false;
            a.scratchCount = 0;
            append(a, a.x, a.y, a.z);
            append(a, a.x, nextY, a.z);
            a.fx = a.x;
            a.fy = nextY;
            a.fz = a.z;
            transition(a, time, CrowdWater.RISE_SPEED);
            a.transitionDuration = dt;
            return false;
        }
        if(!ground){a.hidden=false;a.falling=false;a.fallSpeed=0;return clear(a.x,a.y,a.z,radius,height);}
        if(flat(a.x,a.y,a.z,a.x,a.z,radius,height,true)){a.hidden=false;a.falling=false;a.fallSpeed=0;return true;}
        if(!loaded(a.x,a.z,radius,a.y)||remainingQueries()<2)return false;
        double velocity=Math.min(12,a.fallSpeed+9.8*dt),drop=Math.min(1.8,Math.max(.04,velocity*dt));
        Iterable<VoxelShape> shapes=query(new AABB(a.x-radius,a.y-drop-.03,a.z-radius,a.x+radius,a.y+height,a.z+radius));
        if(shapes==null)return false;double support=Double.NEGATIVE_INFINITY,escape=a.y;boolean blocked=false;
        for(VoxelShape shape:shapes)for(AABB box:shape.toAabbs()){
            if(box.maxX<=a.x-radius||box.minX>=a.x+radius||box.maxZ<=a.z-radius||box.minZ>=a.z+radius)continue;
            if(box.maxY>a.y+.025&&box.minY<a.y+height-.001){blocked=true;escape=Math.max(escape,box.maxY);}
            if(box.maxY<=a.y+.025&&box.maxY>=a.y-drop-.001)support=Math.max(support,box.maxY);
        }
        if(blocked){
            // A newly placed block may engulf an actor. Only accept a clear nearby top; hide sealed bodies.
            if(escape>a.y&&escape<=a.y+DiffuserData.climb(domain)+.001&&clear(a.x,escape,a.z,radius,height)){
                a.y=a.fy=a.renderY=escape;a.x=a.fx=a.renderX;a.z=a.fz=a.renderZ;a.trackCount=0;a.stepMotion=false;
                a.hidden=false;a.falling=false;a.fallSpeed=0;return true;
            }
            a.hidden=true;a.falling=false;a.fallSpeed=0;return false;
        }
        a.hidden=false;
        if(Double.isFinite(support)&&Math.abs(support-a.y)<.026){a.falling=false;a.fallSpeed=0;return true;}
        double destination=Double.isFinite(support)?support:a.y-drop;
        if(!Double.isFinite(destination)||destination>=a.y-.001)return false;
        if (blockedBySable(a.x, a.y, a.z, a.x, destination, a.z, radius, height)) return false;
        // The swept query already found the highest top below the feet and all body overlaps.
        a.scratchCount=0;append(a,a.x,a.y,a.z);append(a,a.x,destination,a.z);
        a.fx=a.x;a.fy=destination;a.fz=a.z;transition(a,time,Math.max(.1,velocity));
        a.transitionDuration=Math.max(.05,Math.min(.15,dt));a.fallSpeed=Double.isFinite(support)?0:velocity;
        a.falling=!Double.isFinite(support);return false;
    }
    private static void freeze(Agent a,double time){
        a.fx=a.x=a.renderX;a.fy=a.y=a.renderY;a.fz=a.z=a.renderZ;a.trackCount=0;a.stepMotion=false;a.lookDuration=0;
        a.facingPlayer=false;a.move=0;a.clock=time;a.fallSpeed=0;
        a.runEffort = 0;
        a.runBlend = 0;
        a.retreatPlayer = -1;
        a.interactionTarget = -1;
        a.interactionMode = 0;
        a.noticingPlayer = -1;
        a.approachSlide = 0;
        a.sight = null;
        a.pursuit = 0;
        a.escapeRunning = false;
        a.crowdWait = 0;
        a.bypass = null;
        a.goalX = Double.NaN;
    }
    private static CrowdSampler.Ghost pose(Agent a,CrowdSampler.Ghost source){
        return new CrowdSampler.Ghost(a.renderX,a.renderY,a.renderZ,(float)a.renderYaw,source.alpha(),source.size(),source.color(),source.idx(),(float)a.gait,locomotion(a));
    }
    private static float locomotion(Agent actor) {
        return actor.floating ? CrowdWater.movement(actor.move) : CrowdPace.movement(actor.move, actor.runBlend);
    }
    private static void idleLook(Agent a,int index,long tick,double time){
        if(a.nextLook==0)a.nextLook=tick+80+Math.floorMod(index*73,141);
        if(tick<a.nextLook)return;
        long phase=Math.floorDiv(tick,100)+index*31L;double turn=Math.sin(phase*2.3999632297)*.9;
        a.lookFrom=a.renderYaw;a.lookTo=a.renderYaw+turn;a.lookStart=time;a.lookDuration=.75;
        a.nextLook=tick+100+Math.floorMod(index*47+(int)phase,181);
    }
    private static boolean interactionArea(Agent actor, int reach) {
        return interactionArea(actor.renderX, actor.renderZ, reach);
    }

    private static boolean interactionArea(double x, double z, int reach) {
        double rangeSquared = (double)reach * reach;
        for (Player player : world.players()) {
            var position = playerPosition(player);
            double dx = x - position.x, dz = z - position.z;
            if (dx * dx + dz * dz <= rangeSquared) return true;
        }
        return false;
    }

    private static void registerBody(Agent actor) {
        if (actor.indexedTick == simulationTick) return;
        actor.indexedTick = simulationTick;
        var body = actor.body;
        SPACING.add(body, actor.renderX, actor.renderY, actor.renderZ, body.radius, body.height, actor.fx, actor.fz);
    }

    private static boolean outsideAttractionRing(double x, double y, double z) {
        if (!WorldSystem.avoidPlayers || WorldSystem.playerRadius >= 0) return true;
        for (Player player : world.players()) {
            var position = playerPosition(player);
            if (Math.abs(y - position.y) >= 3) continue;
            double dx = x - position.x, dz = z - position.z;
            if (dx * dx + dz * dz < PlayerApproach.HOLD_DISTANCE * PlayerApproach.HOLD_DISTANCE - 1e-8) return false;
        }
        return true;
    }

    public static void adjust(CrowdData.Emitter e, double rendererTime, List<CrowdSampler.Ghost> ghosts) {
        if (ghosts.isEmpty()) return;
        Group group = group(e);
        double time = Math.max(simulationTick / 20.0, frameTime);
        for (int i = 0; i < ghosts.size(); i++) {
            CrowdSampler.Ghost seed = ghosts.get(i);
            Agent actor = group.agents.get(seed.idx());
            if (actor.active) display(actor, time);
            ghosts.set(i, actor.active ? pose(actor, seed) : actor.frozen);
        }
    }

    private static void plan(CrowdData.Emitter e, Group group, double time, List<CrowdSampler.Ghost> ghosts) {
        Minecraft mc = Minecraft.getInstance();
        domain = e;
        geometryGroup = group;
        group.activeCount = 0;
        long tick = simulationTick;
        int n = ghosts.size();
        int influence = WorldSystem.playerInfluenceRadius();
        if (group.output.length < n) {
            group.output = new CrowdSampler.Ghost[n];
            group.priority = new byte[n];
        }
        Vec3 viewer = playerPosition(mc.player);
        double activeRadius = Math.clamp(WorldSystem.activeRadius, 1, WorldSystem.MAX_ACTIVE_RADIUS);
        for (int i = 0; i < n; i++) {
            var target = ghosts.get(i);
            Agent existing = group.agents.get(target.idx());
            double x = existing == null ? target.x() : existing.renderX;
            double y = existing == null ? target.y() : existing.renderY;
            double z = existing == null ? target.z() : existing.renderZ;
            double dx = x - viewer.x, dy = y - viewer.y, dz = z - viewer.z;
            if (!WorldSystem.activeEnabled || dx * dx + dy * dy + dz * dz > activeRadius * activeRadius) group.priority[i] = 3;
            else if (existing != null && !outsideAttractionRing(x, y, z)) group.priority[i] = 0;
            else group.priority[i] = (byte)(dx * dx + dy * dy + dz * dz <= 144 ? 1 : 2);
        }
        int start = Math.floorMod(tick * 73, n);
        // Reserve the first opportunities for retreating and nearby actors, then serve the outer range and passive spawns.
        for(int pass=0;pass<4;pass++)for(int ordinal=0;ordinal<n;ordinal++){
            int read=(start+ordinal)%n;CrowdSampler.Ghost g=ghosts.get(read);
            if(group.priority[read]!=pass)continue;
            boolean active = pass != 3;
            group.output[read]=null;Agent a=agent(group,g,e.ground,active);if(a==null)continue;a.seen=tick;
            if(!a.finalSet){a.fx=a.x;a.fy=a.y;a.fz=a.z;a.finalSet=true;display(a,time);}
            if (hasGroundFilter(e) && (CrowdGround.occupied(world, bodyBox(a.renderX, a.renderY, a.renderZ, a.body.radius, a.body.height))
                    || a.trackCount > 0 && CrowdGround.occupied(world, bodyBox(a.fx, a.fy, a.fz, a.body.radius, a.body.height))
                    || !active && !groundAllowed(e, a.renderX, a.renderY, a.renderZ, a.body.radius, a.floating))) {
                discardActor(group, g.idx(), a, tick);
                continue;
            }
            a.standing=WorldSystem.standing(e,g.idx());
            if(!active){
                if(a.active||a.frozen==null){display(a,time);freeze(a,time);a.frozen=pose(a,g);}a.active=false;a.tick=tick;
                if (!a.hidden) { registerBody(a); SPACING.reserve(a.body, a.fx, a.fz); }
                if(!a.hidden)group.output[read]=g;continue;
            }
            if(!a.active){
                freeze(a,time);a.tick=Long.MIN_VALUE;a.frozen=null;
            }
            if (!a.hidden) registerBody(a);
            a.active=true;
            display(a,time);boolean finishing=a.stepMotion&&time<a.transitionStart+a.transitionDuration;
            double r=radius(g),h=height(g);
            var standingThreat = a.standing && e.subLevel == null && SableObstacles.enabled()
                    ? SableObstacles.approaching(bodyBox(a.renderX, a.renderY, a.renderZ, r, h)) : null;
            int period = a.standing && !a.falling && !(a.floating && a.stepMotion) ? 10 : 2;
            if (standingThreat != null || a.standing && (pass == 0 || influence > 0 && interactionArea(a, influence))) period = 2;
            long age = a.tick == Long.MIN_VALUE ? period + 1L : tick - a.tick;
            boolean ready = age > period || age == period && Math.floorMod(tick + g.idx(), period) == 0;
            if (!finishing && ready) {
                if (remainingQueries() > 0 || flat(a.renderX,a.renderY,a.renderZ,a.renderX,a.renderZ,r,h,true)) {
                    double elapsed = a.tick == Long.MIN_VALUE ? period / 20.0 : (tick - a.tick) / 20.0;
                    double dt = Math.clamp(elapsed, .05, .15);
                    a.x=a.renderX;a.y=a.renderY;a.z=a.renderZ;
                    a.runEffort = 0;
                    if(settle(a,r,h,e.ground,time,dt)){
                        if (!groundAllowed(e, a.x, a.y, a.z, r, a.floating)) {
                            discardActor(group, g.idx(), a, tick);
                            continue;
                        }
                        registerBody(a);
                        int previousTarget = a.retreatPlayer;
                        Player nearest = interactionPlayer(mc, a, g.idx(), influence);
                        SPACING.nearby(a.body, a.x, a.y, a.z, NEIGHBORS);
                        double overlap = CrowdSpacing.pressure(a.body, NEIGHBORS, a.x, a.z, PRESSURE);
                        boolean approaching = nearest != null && WorldSystem.playerRadius < 0;
                        boolean retreating = nearest != null && !approaching && a.interactionStyle != CrowdPace.Style.WALK;
                        updateEscapePace(a, nearest, previousTarget, influence, elapsed);
                        int target = nearest == null ? -1 : nearest.getId();
                        Vec3 targetPosition = nearest == null ? null : playerPosition(nearest);
                        if (a.interactionTarget != target || a.interactionMode != dwellMode || approaching
                                && Math.hypot(targetPosition.x - a.playerX, targetPosition.z - a.playerZ) > .08) {
                            a.approachSlide = 0;
                            a.approachSide = 0;
                        }
                        a.interactionTarget = target;
                        a.interactionMode = dwellMode;
                        a.facingPlayer = !a.floating && (approaching || (retreating
                                && a.interactionStyle == CrowdPace.Style.BACKPEDAL && !a.escapeRunning));
                        if (targetPosition != null) {
                            a.playerX = targetPosition.x;
                            a.playerZ = targetPosition.z;
                            a.lookDuration = 0;
                            a.noticingPlayer = -1;
                        }
                        boolean insideStructure = blockedBySable(a.x, a.y, a.z, a.x, a.y, a.z, r, h);
                        var threat = e.subLevel == null && !a.standing
                                ? SableObstacles.approaching(bodyBox(a.x, a.y, a.z, r, h)) : standingThreat;
                        boolean madeRoom = threat != null && avoidStructure(e, a, threat, r, h, time, dt);
                        if (insideStructure && !madeRoom) madeRoom = leaveStructure(e, a, r, h, time, dt);
                        if (threat == null && !insideStructure && approaching) madeRoom = makeRoomForPlayer(e, a, g.idx(), r, h, time, dt);
                        if (insideStructure && !madeRoom) a.hidden = true;
                        if (threat == null && !insideStructure && !madeRoom
                                && (overlap < .003 || !recoverSpacing(e, a, r, h, time, dt, overlap, approaching, retreating))) {
                            if (approaching || retreating) {
                                moveRelativeToPlayer(e, a, g.idx(), r, h, time, dt, influence, approaching);
                            } else if (nearest != null || !noticeWaitingPlayer(mc, a, g.idx(), influence, time)) {
                                moveWithFlow(e, a, g.idx(), nearest, influence, r, h, tick, time, dt);
                            }
                        }
                        if (a.transitionStart == time) {
                            if (!a.stepMotion) a.transitionDuration = Math.max(a.transitionDuration, Math.min(.25, elapsed));
                            if (e.isLine()) CrowdFlow.moved(e, a.flow, a.fx, a.fz, Math.hypot(a.fx - a.x, a.fz - a.z));
                        }
                        SPACING.reserve(a.body, a.fx, a.fz);
                        a.x=a.fx;a.y=a.fy;a.z=a.fz;
                    }
                    if (remainingQueries() > 0 || a.transitionStart == time) a.tick=tick;
                }
            }
            if(!a.hidden){group.output[read]=g;group.activeCount++;}
        }
        int write=0;for(int i=0;i<n;i++){if(group.output[i]!=null)ghosts.set(write++,group.output[i]);group.output[i]=null;}ghosts.subList(write,n).clear();
        if(tick%100==0){int count=WorldSystem.count(e);group.agents.keySet().removeIf(i->i>=count&&!CrowdPresence.keep(e,i));}
    }
    private static Player interactionPlayer(Minecraft mc, Agent actor, int index, int range) {
        if (range > 0 && WorldSystem.playerRadius > 0 && actor.interactionStyle == CrowdPace.Style.BACKPEDAL) {
            if (mc.level.getEntity(actor.retreatPlayer) instanceof Player tracked && tracked.isAlive()) {
                var position = playerPosition(tracked);
                if (Math.abs(actor.y - position.y) < 3
                        && CrowdPace.holdsRetreat(Math.hypot(actor.x - position.x, actor.z - position.z), range)
                        && canInteract(mc, actor, tracked, index, false)) return tracked;
            }
            Player nearest = nearestPlayer(mc, actor, index, range, false);
            if (nearest != null && nearest.getId() != actor.retreatPlayer) {
                var random = ThreadLocalRandom.current();
                actor.escapeReaction = random.nextDouble(.28, .60);
                actor.escapeEffort = random.nextDouble(.7, 1);
            }
            actor.retreatPlayer = nearest == null ? -1 : nearest.getId();
            return nearest;
        }
        actor.retreatPlayer = -1;
        return nearestPlayer(mc, actor, index, range, false);
    }

    private static void updateEscapePace(Agent actor, Player target, int previousTarget, int range, double elapsed) {
        if (actor.floating || target == null || actor.retreatPlayer == -1 || actor.retreatPlayer != previousTarget) {
            actor.pursuit = 0;
            actor.escapeRunning = false;
            return;
        }
        // Measure the player's approach against the same actor position for both samples.
        double oldDistance = Math.hypot(actor.x - actor.playerX, actor.z - actor.playerZ);
        var position = playerPosition(target);
        double distance = Math.hypot(actor.x - position.x, actor.z - position.z);
        actor.pursuit = CrowdPace.pursuit(actor.pursuit, oldDistance - distance, elapsed);
        actor.escapeRunning = CrowdPace.escapeRunning(actor.escapeRunning, actor.pursuit, distance, range, actor.escapeReaction);
    }

    private static Player nearestPlayer(Minecraft mc, Agent actor, int index, int range, boolean notice) {
        if (range == 0 || dwellMode == 0) return null;
        Player nearest = null;
        double nearestSquared = (double) range * range;
        for (Player player : mc.level.players()) {
            var position = playerPosition(player);
            if (Math.abs(actor.y - position.y) >= 3) continue;
            double dx = actor.x - position.x, dz = actor.z - position.z;
            double squared = dx * dx + dz * dz;
            if ((squared < nearestSquared || nearest == null && squared <= nearestSquared + 1e-8)
                    && canInteract(mc, actor, player, index, notice)) {
                nearest = player;
                nearestSquared = squared;
            }
        }
        return nearest;
    }

    private static boolean noticeWaitingPlayer(Minecraft mc, Agent actor, int index, int range, double time) {
        Player notice = nearestPlayer(mc, actor, index, range, true);
        if (notice == null) {
            if (actor.noticingPlayer != -1) {
                actor.noticingPlayer = -1;
                actor.lookDuration = 0;
            }
            return false;
        }
        holdPosition(actor);
        if (actor.noticingPlayer != notice.getId() || time >= actor.lookStart + actor.lookDuration) {
            var position = playerPosition(notice);
            double yaw = Math.atan2(position.x - actor.x, position.z - actor.z);
            actor.noticingPlayer = notice.getId();
            actor.lookFrom = actor.renderYaw;
            actor.lookTo = CrowdFlow.rotate(actor.renderYaw, yaw, Math.PI);
            actor.lookStart = time;
            actor.lookDuration = .45 + Math.floorMod(index * 19, 31) / 100.0;
        }
        return true;
    }

    private static boolean canInteract(Minecraft mc, Agent actor, Player player, int index, boolean notice) {
        boolean tracking = actor.interactionMode == dwellMode && actor.interactionTarget == player.getId();
        var dwell = PLAYER_DWELL.get(player.getId());
        long age = dwell == null ? -1 : simulationTick - dwell.since;
        int delay = notice ? PlayerApproach.noticeDelay(index, dwellMode) : PlayerApproach.dwellTicks(dwellMode);
        if (age < delay && (notice || !tracking && !PlayerApproach.perceptive(index))) return false;
        // A character that has spotted the player can run away facing forward while it still has line of sight.
        var position = playerPosition(player);
        if (!notice && !(tracking && dwellMode > 0) && !PlayerApproach.seesDirection(actor.renderYaw,
                position.x - actor.x, position.z - actor.z, tracking)) return false;
        return canSeePlayer(mc, actor, player);
    }

    private static boolean canSeePlayer(Minecraft mc, Agent actor, Player player) {
        var from = new Vec3(actor.x, actor.y + actor.body.height * .85, actor.z);
        if (plotFrame != null) from = plotFrame.toWorld(from);
        var to = player.getEyePosition();
        Sight sight = actor.sight;
        if (sight != null && sight.player == player.getId() && simulationTick - sight.tick < 3
                && sight.from.distanceToSqr(from) < .12 && sight.to.distanceToSqr(to) < .12) return sight.clear;
        boolean clear = mc.level.clip(new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player))
                .getType() == HitResult.Type.MISS;
        actor.sight = new Sight(player.getId(), simulationTick, from, to, clear);
        return clear;
    }

    private static void holdPosition(Agent actor) {
        actor.trackCount = 0;
        actor.stepMotion = false;
        actor.fx = actor.x;
        actor.fy = actor.y;
        actor.fz = actor.z;
    }

    private static boolean leaveStructure(CrowdData.Emitter row, Agent actor, double radius, double height, double time, double dt) {
        double step = 1.8 * dt;
        for (int turn = 0; turn < 8; turn++) {
            double heading = actor.flow.heading + turn * Math.TAU / 8;
            double x = actor.x + Math.sin(heading) * step, z = actor.z + Math.cos(heading) * step;
            double y = trace(actor.x, actor.y, actor.z, x, z, radius, height, row.ground, actor);
            if (!Double.isFinite(y)) continue;
            actor.fx = x;
            actor.fy = y;
            actor.fz = z;
            actor.flow.heading = heading;
            transition(actor, time, step / dt);
            return true;
        }
        return false;
    }

    private static boolean avoidStructure(CrowdData.Emitter row, Agent actor, SableObstacles.Approach threat,
                                          double radius, double height, double time, double dt) {
        var obstacle = threat.obstacle();
        if (!actor.standing && row.isLine() && SableObstacles.speed(obstacle) < .22) {
            double pace = Math.clamp(row.speed * dt, .05, .38);
            if (actor.bypass != null && actor.bypass.id().equals(obstacle.id())
                    && followStructure(row, actor, obstacle, actor.bypass, radius, height, time, dt, pace)) return true;
            double[] velocity = CrowdFlow.velocity(row, actor.flow, actor.x, actor.z, radius);
            if (Math.hypot(velocity[0], velocity[1]) > .01
                    && beginBypass(row, actor, obstacle, Math.atan2(velocity[0], velocity[1]), radius, height, time, dt, pace)) return true;
        }
        double speed = actor.floating ? CrowdWater.SWIM_SPEED : 1.45 + threat.urgency() * 2.45;
        double step = Math.min(.48, speed * dt);
        for (double offset : AVOID_TURNS) {
            double heading = threat.heading() + offset;
            double dx = Math.sin(heading) * step, dz = Math.cos(heading) * step;
            if (!CrowdSpacing.permits(actor.body, NEIGHBORS, actor.x, actor.z, dx, dz)) continue;
            double x = actor.x + dx, z = actor.z + dz;
            double y = trace(actor.x, actor.y, actor.z, x, z, radius, height, row.ground, actor);
            if (!Double.isFinite(y)) continue;
            actor.fx = x;
            actor.fy = y;
            actor.fz = z;
            actor.facingPlayer = false;
            actor.lookDuration = 0;
            actor.flow.heading = heading;
            actor.runEffort = actor.floating ? 0 : threat.urgency();
            transition(actor, time, step / dt);
            actor.toYaw = CrowdFlow.rotate(actor.fromYaw, heading, 8 * actor.transitionDuration);
            return true;
        }
        return false;
    }

    private static boolean recoverSpacing(CrowdData.Emitter emitter, Agent actor,
                                          double radius, double height, double time, double dt, double overlap,
                                          boolean approaching, boolean retreating) {
        double heading = Math.atan2(PRESSURE[0], PRESSURE[1]);
        double step = Math.min(.20, 1.4 * dt);
        for (int pass = 0; pass < 2; pass++, step *= .45) {
            for (int direction = 0; direction < 8; direction++) {
                double angle = heading + direction * Math.PI / 4 + pass * Math.PI / 8;
                double dx = Math.sin(angle) * step, dz = Math.cos(angle) * step;
                if ((approaching || retreating) && !allowsInteractionStep(actor.x - actor.playerX,
                        actor.z - actor.playerZ, dx, dz, approaching)) continue;
                if (!CrowdSpacing.permits(actor.body, NEIGHBORS, actor.x, actor.z, dx, dz, overlap)) continue;
                double x = actor.x + dx, z = actor.z + dz;
                double y = trace(actor.x, actor.y, actor.z, x, z, radius, height, emitter.ground, actor);
                if (Double.isFinite(y)) {
                    actor.fx = x;
                    actor.fy = y;
                    actor.fz = z;
                    transition(actor, time, 1.4);
                    actor.toYaw = actor.fromYaw;
                    return true;
                }
                if (remainingQueries() == 0) return false;
            }
        }
        return false;
    }

    private static boolean allowsInteractionStep(double x, double z, double dx, double dz, boolean approaching) {
        return approaching ? PlayerApproach.allowsStep(x, z, dx, dz) : CrowdPace.movesOutward(x, z, dx, dz);
    }

    private static boolean makeRoomForPlayer(CrowdData.Emitter emitter, Agent actor, int index, double radius,
                                              double height, double time, double dt) {
        double x = actor.x - actor.playerX, z = actor.z - actor.playerZ;
        double distance = Math.hypot(x, z);
        boolean retreat = distance < PlayerApproach.HOLD_DISTANCE - .002;
        if (!retreat && !CrowdSpacing.yieldForRetreat(actor.body, NEIGHBORS, actor.x, actor.z, actor.playerX, actor.playerZ, YIELD)) {
            return false;
        }
        double heading = retreat ? (distance < .001 ? index * 2.3999632297 : Math.atan2(x, z)) : Math.atan2(YIELD[0], YIELD[1]);
        double speed = Math.clamp(emitter.speed, 1.8, 2.6);
        double length = retreat ? Math.min(speed * dt, PlayerApproach.RETREAT_DISTANCE - distance) : speed * dt;
        for (double turn : AVOID_TURNS) {
            double dx = Math.sin(heading + turn) * length, dz = Math.cos(heading + turn) * length;
            if (retreat && Math.hypot(x + dx, z + dz) < distance + .002) continue;
            if (!PlayerApproach.allowsStep(x, z, dx, dz)
                    || !CrowdSpacing.permits(actor.body, NEIGHBORS, actor.x, actor.z, dx, dz)) continue;
            double targetX = actor.x + dx, targetZ = actor.z + dz;
            double floor = trace(actor.x, actor.y, actor.z, targetX, targetZ, radius, height, emitter.ground, actor);
            if (!Double.isFinite(floor)) continue;
            actor.fx = targetX;
            actor.fy = floor;
            actor.fz = targetZ;
            transition(actor, time, speed);
            return true;
        }
        // Keep the outgoing lane free while the blocked actor retries on the following tick.
        if (!retreat) holdPosition(actor);
        return !retreat;
    }

    private static void moveRelativeToPlayer(CrowdData.Emitter emitter, Agent actor, int index,
                                             double radius, double height, double time, double dt,
                                             int range, boolean approaching) {
        holdPosition(actor);
        double offsetX = actor.x - actor.playerX, offsetZ = actor.z - actor.playerZ;
        double distance = Math.hypot(offsetX, offsetZ);
        if (approaching && distance >= PlayerApproach.HOLD_DISTANCE && distance < PlayerApproach.HOLD_DISTANCE + .025) return;
        double baseSpeed = Math.clamp(emitter.speed, .8, 5);
        double walkSpeed = approaching ? baseSpeed : Math.min(3, CrowdPace.repulsionSpeed(emitter.speed, distance, range));
        double effort = actor.interactionStyle == CrowdPace.Style.RUN
                ? CrowdPace.runningEffort(approaching, distance, range) : 0;
        if (actor.escapeRunning) effort = actor.escapeEffort;
        double speed = CrowdPace.speed(walkSpeed, baseSpeed, effort);
        if (actor.floating) speed = Math.min(speed, CrowdWater.SWIM_SPEED);
        double limit = approaching ? speed * dt : Math.min(speed * dt, Math.max(0, range - distance));
        double step = approaching ? PlayerApproach.displacement(distance, limit) : limit;
        double away = distance < .001 ? index * 2.3999632297 : Math.atan2(offsetX, offsetZ);
        double pressure = approaching ? .25 : 1;
        double dxWanted = Math.sin(away) * step + PRESSURE[0] * pressure;
        double dzWanted = Math.cos(away) * step + PRESSURE[1] * pressure;
        double wanted = Math.hypot(dxWanted, dzWanted);
        double length = Math.min(limit, wanted);
        if (length < .001) return;
        if (!CrowdBounds.segment(emitter, actor.x, actor.z, actor.x + dxWanted * length / wanted,
                actor.z + dzWanted * length / wanted, radius)
                && followBoundary(emitter, actor, radius, height, time, dt, length, true, !approaching, effort)) return;
        double heading = Math.atan2(dxWanted, dzWanted);
        // Allow tangential escape from compression without crossing the player-side limit.
        boolean crowded = false;
        for (double turn : AVOID_TURNS) {
            double direction = heading + turn;
            double dx = Math.sin(direction) * length, dz = Math.cos(direction) * length;
            if (!allowsInteractionStep(offsetX, offsetZ, dx, dz, approaching)) continue;
            double newDistance = Math.hypot(offsetX + dx, offsetZ + dz);
            if (approaching && step < -.003 && newDistance > distance - .003) continue;
            if (!CrowdSpacing.permits(actor.body, NEIGHBORS, actor.x, actor.z, dx, dz)) {
                crowded = true;
                continue;
            }
            double x = actor.x + dx, z = actor.z + dz;
            double y = trace(actor.x, actor.y, actor.z, x, z, radius, height, emitter.ground, actor);
            if (Double.isFinite(y)) {
                if (turnForEscape(actor, direction, time, dt)) return;
                actor.fx = x;
                actor.fy = y;
                actor.fz = z;
                transition(actor, time, speed);
                if (approaching ? newDistance < distance - .001 : newDistance > distance + .001) {
                    actor.runEffort = effort;
                }
                if (approaching) {
                    actor.approachSlide = Math.max(0, actor.approachSlide - 4 * Math.max(0, distance - newDistance));
                } else {
                    actor.flow.heading = Math.atan2(dx, dz);
                    if (!actor.facingPlayer) {
                        actor.toYaw = CrowdFlow.rotate(actor.fromYaw, actor.flow.heading, 8 * actor.transitionDuration);
                    }
                }
                return;
            }
            if (!canSteer(actor.x, actor.y, actor.z, radius, height) || remainingQueries() == 0) break;
        }
        if (approaching && crowded && distance > PlayerApproach.HOLD_DISTANCE + .10
                && shiftAlongCrowd(emitter, actor, index, radius, height, time, dt, offsetX, offsetZ, distance, range)) return;
        if (emitter.isLine()) followBoundary(emitter, actor, radius, height, time, dt, length, true, !approaching, effort);
    }

    private static boolean shiftAlongCrowd(CrowdData.Emitter emitter, Agent actor, int index, double radius,
                                           double height, double time, double dt, double x, double z, double distance,
                                           int range) {
        double budget = 2.4 + Math.floorMod(index * 23, 17) * .12;
        double speed = Math.clamp(emitter.speed * .7, .6, 1.8);
        double step = Math.min(speed * dt, budget - actor.approachSlide);
        if (step < .01) return false;
        double inwardX = -x / distance, inwardZ = -z / distance;
        int preferred = actor.approachSide == 0 ? ((index & 1) == 0 ? 1 : -1) : actor.approachSide;
        preferred = CrowdSpacing.approachSide(actor.body, NEIGHBORS, actor.x, actor.z, inwardX, inwardZ, preferred);
        for (int side = preferred; side != 0; side = side == preferred ? -preferred : 0) {
            for (double inward : APPROACH_SIDESTEPS) {
                double across = side * Math.sqrt(1 - inward * inward);
                double dx = (inwardX * inward - inwardZ * across) * step;
                double dz = (inwardZ * inward + inwardX * across) * step;
                if (Math.hypot(x + dx, z + dz) > range || !PlayerApproach.allowsStep(x, z, dx, dz)
                        || !CrowdSpacing.permits(actor.body, NEIGHBORS, actor.x, actor.z, dx, dz)) continue;
                double tx = actor.x + dx, tz = actor.z + dz;
                double floor = trace(actor.x, actor.y, actor.z, tx, tz, radius, height, emitter.ground, actor);
                if (Double.isFinite(floor)) {
                    actor.fx = tx;
                    actor.fy = floor;
                    actor.fz = tz;
                    actor.approachSide = side;
                    actor.approachSlide += step;
                    transition(actor, time, speed);
                    return true;
                }
                if (remainingQueries() == 0) return false;
            }
        }
        return false;
    }

    private static boolean turnForEscape(Agent actor, double direction, double time, double dt) {
        if (!actor.escapeRunning || Math.cos(direction - actor.renderYaw) >= .7) return false;
        actor.lookFrom = actor.renderYaw;
        actor.lookTo = CrowdFlow.rotate(actor.renderYaw, direction, 11 * dt);
        actor.lookStart = time;
        actor.lookDuration = dt;
        return true;
    }

    private record BoundaryNormal(double x, double z, boolean onCenterline) {}

    private static BoundaryNormal boundaryNormal(CrowdData.Emitter emitter, double x, double z) {
        if (DiffuserData.isDiffuser(emitter)) {
            double dx = x - emitter.a[0], dz = z - emitter.a[2];
            double length = Math.hypot(dx, dz);
            return length > .001 ? new BoundaryNormal(dx / length, dz / length, false) : null;
        }
        boolean strip = emitter.isLine();
        boolean polygon = !strip && CrowdBounds.polygon(emitter);
        if (!strip && !polygon) {
            double left = x - Math.min(emitter.a[0], emitter.b[0]);
            double right = Math.max(emitter.a[0], emitter.b[0]) - x;
            double near = z - Math.min(emitter.a[2], emitter.b[2]);
            double far = Math.max(emitter.a[2], emitter.b[2]) - z;
            if (Math.min(left, right) <= Math.min(near, far)) return new BoundaryNormal(left < right ? -1 : 1, 0, false);
            return new BoundaryNormal(0, near < far ? -1 : 1, false);
        }

        List<double[]> points = strip ? NodeGeometry.path(emitter) : NodeGeometry.polygon(emitter);
        double closest = Double.POSITIVE_INFINITY;
        double outwardX = 0, outwardZ = 0;
        int segments = strip ? points.size() - 1 : points.size();
        for (int i = 0; i < segments; i++) {
            double[] start = points.get(i), end = points.get((i + 1) % points.size());
            double dx = end[0] - start[0], dz = end[2] - start[2];
            double squared = dx * dx + dz * dz;
            if (squared < 1e-8) continue;
            double offsetX = x - start[0], offsetZ = z - start[2];
            double fraction = Math.clamp((offsetX * dx + offsetZ * dz) / squared, 0, 1);
            offsetX -= dx * fraction;
            offsetZ -= dz * fraction;
            double distance = Math.hypot(offsetX, offsetZ);
            if (distance >= closest) continue;
            closest = distance;
            double sign = strip ? 1 : -1;
            double length = Math.sqrt(squared);
            outwardX = distance < .001 ? dz / length : offsetX / distance * sign;
            outwardZ = distance < .001 ? -dx / length : offsetZ / distance * sign;
        }
        return Double.isFinite(closest) ? new BoundaryNormal(outwardX, outwardZ, closest < .001) : null;
    }

    private static boolean followBoundary(CrowdData.Emitter emitter, Agent actor, double radius, double height,
                                          double time, double dt, double length, boolean keepPlayerDistance,
                                          boolean repelled, double effort) {
        if (remainingQueries() == 0 && !flat(actor.x, actor.y, actor.z, actor.x, actor.z, radius, height, false)) return false;
        BoundaryNormal normal = boundaryNormal(emitter, actor.x, actor.z);
        if (normal == null) return false;
        double normalX = normal.x(), normalZ = normal.z();
        // Start tangent to the strip, then bend toward its interior if a wall blocks that direction.
        double tangentX = -normalZ, tangentZ = normalX;
        double headingDot = tangentX * Math.sin(actor.flow.heading) + tangentZ * Math.cos(actor.flow.heading);
        if (emitter.isLine() && Math.abs(headingDot) < .25) {
            double[] flow = CrowdFlow.velocity(emitter, actor.flow, actor.x, actor.z, radius);
            headingDot = tangentX * flow[0] + tangentZ * flow[1];
        }
        int preferred = headingDot >= 0 ? 1 : -1;
        if (repelled && !actor.floating) effort = Math.max(effort, .7);
        double speed = repelled && !actor.floating ? CrowdPace.speed(length / dt, emitter.speed, effort) : length / dt;
        double step = Math.min(.45, speed * dt);
        for (double turn : BOUNDARY_TURNS) {
            if (turn > 0 && normal.onCenterline()) break;
            int sides = turn == Math.PI / 2 ? 1 : 2;
            for (int side = 0; side < sides; side++) {
                int direction = side == 0 ? preferred : -preferred;
                double dx = step * (direction * tangentX * Math.cos(turn) - normalX * Math.sin(turn));
                double dz = step * (direction * tangentZ * Math.cos(turn) - normalZ * Math.sin(turn));
                double x = actor.x + dx, z = actor.z + dz;
                if (!CrowdBounds.segment(emitter, actor.x, actor.z, x, z, radius)
                        || keepPlayerDistance && !PlayerApproach.allowsStep(actor.x - actor.playerX, actor.z - actor.playerZ, dx, dz)
                        || !CrowdSpacing.permits(actor.body, NEIGHBORS, actor.x, actor.z, dx, dz)) continue;
                if (remainingQueries() == 0 && !flat(actor.x, actor.y, actor.z, x, z, radius, height, false)) continue;
                double y = trace(actor.x, actor.y, actor.z, x, z, radius, height, emitter.ground, actor);
                if (!Double.isFinite(y)) continue;
                double heading = Math.atan2(dx, dz);
                if (turnForEscape(actor, heading, time, dt)) return true;
                actor.fx = x;
                actor.fy = y;
                actor.fz = z;
                actor.flow.heading = heading;
                actor.runEffort = effort;
                if (repelled) actor.facingPlayer = false;
                transition(actor, time, step / dt);
                if (repelled && !actor.floating) actor.toYaw = CrowdFlow.rotate(actor.fromYaw, heading, 8 * actor.transitionDuration);
                return true;
            }
        }
        return false;
    }

    private static void moveWithFlow(CrowdData.Emitter e, Agent a, int index, Player nearest, int influence,
                                     double r, double h, long tick, double time, double dt) {
        double y = a.y;
        boolean wander = !e.isLine() && !a.standing && nearest == null;
        if (wander && tick - a.goalProgressTick > 25 && Double.isFinite(a.goalX)) a.flow.stuck = 21;
        double[] velocity = a.standing ? new double[]{0, 0} : CrowdFlow.velocity(e, a.flow, a.x, a.z, r);
        if (nearest != null) {
            var position = playerPosition(nearest);
            double dx = a.x - position.x, dz = a.z - position.z;
            double distance = Math.hypot(dx, dz), proximity = distance;
            if (distance < .001) {
                double angle = index * 2.3999632297;
                dx = Math.sin(angle);
                dz = Math.cos(angle);
                distance = 1;
            }
            double strength = CrowdPace.repulsionSpeed(e.speed, proximity, influence);
            velocity[0] += dx / distance * strength;
            velocity[1] += dz / distance * strength;
        }
        velocity[0] += PRESSURE[0] / dt;
        velocity[1] += PRESSURE[1] / dt;
        double speed = Math.min(a.floating ? CrowdWater.SWIM_SPEED : 5, Math.hypot(velocity[0], velocity[1]));
        if (nearest == null && e.isLine()) speed = NodeGeometry.bendSpeed(e, a.flow.progress, speed);
        if (wander && speed > .01) {
            double distance = Math.hypot(a.flow.targetX - a.x, a.flow.targetZ - a.z);
            if (a.goalX != a.flow.targetX || a.goalZ != a.flow.targetZ || distance < a.goalDistance - .09) {
                a.goalX = a.flow.targetX;
                a.goalZ = a.flow.targetZ;
                a.goalDistance = distance;
                a.goalProgressTick = tick;
            }
            // Keep the turning radius smaller than the remaining distance to the waypoint.
            speed = Math.min(speed, Math.max(.38, distance * 2.2));
        }
        if (speed <= .01) {
            if (a.standing) {
                a.trackCount = 0;
                a.stepMotion = false;
                idleLook(a, index, tick, time);
            }
            return;
        }
        a.lookDuration = 0;
        double desired = Math.atan2(velocity[0], velocity[1]), maxTurn = 3.5 * dt;
        boolean terrainChoice = !a.standing && nearest == null && hasGroundFilter(e);
        if (wander && !terrainChoice && Math.abs(CrowdFlow.rotate(0, desired - a.flow.heading, Math.PI)) > 1.05) {
            turnInPlace(a, desired, time, dt);
            return;
        }
        double step = speed * dt;
        if (a.bypass != null) {
            var hull = SableObstacles.find(a.bypass.id(), ownStructure(), plotFrame, bodyBox(a.x, y, a.z, r, h).inflate(6));
            if (hull != null && followStructure(e, a, hull, a.bypass, r, h, time, dt, step)) return;
            a.bypass = null;
        }
        if (!wander && !CrowdBounds.segment(e, a.x, a.z, a.x + Math.sin(desired) * step, a.z + Math.cos(desired) * step, r)
                && followBoundary(e, a, r, h, time, dt, step, nearest != null, nearest != null, 0)) {
            a.crowdWait = 0;
            return;
        }
        double previous = Double.NaN;
        boolean blockedByCrowd = false;
        for (double turn : terrainChoice || canSteer(a.x, y, a.z, r, h) ? AVOID_TURNS : DIRECT_TURN) {
            double heading = terrainChoice ? desired + turn : CrowdFlow.rotate(a.flow.heading, desired + turn, maxTurn);
            if (Double.isFinite(previous) && Math.abs(heading - previous) < .01) continue;
            previous = heading;
            double dx = Math.sin(heading) * speed * dt, dz = Math.cos(heading) * speed * dt;
            if (!CrowdSpacing.permits(a.body, NEIGHBORS, a.x, a.z, dx, dz)) {
                blockedByCrowd = true;
                dx *= .40;
                dz *= .40;
                if (!CrowdSpacing.permits(a.body, NEIGHBORS, a.x, a.z, dx, dz)) continue;
            }
            double nx = a.x + dx, nz = a.z + dz;
            double ny = trace(a.x, y, a.z, nx, nz, r, h, e.ground, a);
            if (Double.isFinite(ny)) {
                if (terrainChoice && Math.abs(CrowdFlow.rotate(0, heading - a.flow.heading, Math.PI)) > .60) {
                    turnInPlace(a, heading, time, dt);
                    return;
                }
                double distance = Math.hypot(nx - a.x, nz - a.z);
                a.fx = nx;
                a.fy = ny;
                a.fz = nz;
                a.flow.heading = heading;
                a.crowdWait = 0;
                transition(a, time, distance / dt);
                if (!e.isLine()) CrowdFlow.moved(e, a.flow, nx, nz, distance);
                return;
            }
            var blocker = SableObstacles.blocker();
            if (blocker != null && beginBypass(e, a, blocker, desired, r, h, time, dt, step)) return;
            if (remainingQueries() == 0 && !flat(a.x, y, a.z, nx, nz, r, h, false)) break;
        }
        if (e.isLine() && followBoundary(e, a, r, h, time, dt, step, nearest != null, nearest != null, 0)) return;
        if (blockedByCrowd) {
            if (!a.standing) {
                a.flow.heading = CrowdFlow.rotate(a.flow.heading, desired, maxTurn);
                if (!e.isLine()) CrowdFlow.moved(e, a.flow, a.x, a.z, 0);
                if (++a.crowdWait >= 2 && nearest == null) sidestepNeighbor(e, a, r, h, time, dt, step);
            }
            return;
        }
        a.crowdWait = 0;
        if (tick >= a.sideUntil) {
            a.turnSide = (index & 1) == 0 ? 1 : -1;
            a.sideUntil = tick + 20;
        }
        double forward = CrowdFlow.rotate(a.flow.heading, desired, maxTurn);
        double fx = a.x + Math.sin(forward) * speed * dt, fz = a.z + Math.cos(forward) * speed * dt;
        boolean boundary = !CrowdBounds.segment(e, a.x, a.z, fx, fz, r);
        if (boundary || remainingQueries() > 0) {
            a.flow.heading = CrowdFlow.rotate(a.flow.heading, boundary ? desired : desired + a.turnSide * Math.PI / 2, maxTurn);
            if (!a.standing) CrowdFlow.moved(e, a.flow, a.x, a.z, 0);
        }
    }

    private static boolean beginBypass(CrowdData.Emitter row, Agent actor, SablePlots.Structure hull, double heading,
                                       double radius, double height, double time, double dt, double step) {
        var footprint = SableObstacles.Footprint.of(hull, plotFrame, heading);
        double side = footprint.side(actor.x, actor.z);
        double center = (footprint.left() + footprint.right()) * .5;
        int preferred = Math.abs(side - center) < .1 ? actor.turnSide : side < center ? -1 : 1;
        return followStructure(row, actor, hull, new SableObstacles.Bypass(hull.id(), heading, preferred, 0), radius, height, time, dt, step)
                || followStructure(row, actor, hull, new SableObstacles.Bypass(hull.id(), heading, -preferred, 0), radius, height, time, dt, step);
    }

    private static boolean followStructure(CrowdData.Emitter row, Agent actor, SablePlots.Structure hull, SableObstacles.Bypass bypass,
                                           double radius, double height, double time, double dt, double step) {
        var footprint = SableObstacles.Footprint.of(hull, plotFrame, bypass.heading());
        double margin = radius + (row.subLevel == null ? SableObstacles.clearance(hull) + .12 : .20);
        double sideTarget = bypass.side() < 0 ? footprint.left() - margin : footprint.right() + margin;
        double along = footprint.along(actor.x, actor.z), side = footprint.side(actor.x, actor.z);
        double far = footprint.far() + margin;
        if (along >= far - .04) return false;
        var exit = footprint.point(far, sideTarget, actor.y);
        if (!CrowdBounds.inside(row, exit.x, exit.z, radius)) return false;
        int stage = bypass.stage();
        if (bypass.side() * (side - sideTarget) >= -.04) stage = 1;
        Vec3 target = stage == 0 ? footprint.point(Math.min(along, footprint.near() - margin), sideTarget, actor.y) : exit;
        if (!CrowdBounds.inside(row, target.x, target.z, radius)) return false;
        double dx = target.x - actor.x, dz = target.z - actor.z;
        double distance = Math.hypot(dx, dz);
        if (distance < .025) return false;
        double fraction = Math.min(1, step / distance);
        dx *= fraction; dz *= fraction;
        if (!CrowdSpacing.permits(actor.body, NEIGHBORS, actor.x, actor.z, dx, dz)) return false;
        double x = actor.x + dx, z = actor.z + dz;
        double y = trace(actor.x, actor.y, actor.z, x, z, radius, height, row.ground, actor);
        if (!Double.isFinite(y)) return false;
        actor.bypass = new SableObstacles.Bypass(bypass.id(), bypass.heading(), bypass.side(), stage);
        actor.fx = x;
        actor.fy = y;
        actor.fz = z;
        actor.flow.heading = Math.atan2(dx, dz);
        actor.crowdWait = 0;
        transition(actor, time, distance * fraction / dt);
        return true;
    }

    private static void turnInPlace(Agent actor, double heading, double time, double dt) {
        actor.flow.heading = CrowdFlow.rotate(actor.flow.heading, heading, 5 * dt);
        actor.lookFrom = actor.renderYaw;
        actor.lookTo = CrowdFlow.rotate(actor.renderYaw, actor.flow.heading, 5 * dt);
        actor.lookStart = time;
        actor.lookDuration = dt;
    }

    private static void sidestepNeighbor(CrowdData.Emitter emitter, Agent actor, double radius,
                                         double height, double time, double dt, double step) {
        double length = Math.min(step, .16);
        double heading = actor.flow.heading;
        // A short move to either side can release opposing walkers while preserving the route.
        for (int side = 1; side >= -1; side -= 2) {
            double dx = Math.cos(heading) * length * side;
            double dz = -Math.sin(heading) * length * side;
            if (!CrowdSpacing.permits(actor.body, NEIGHBORS, actor.x, actor.z, dx, dz)) continue;
            double x = actor.x + dx, z = actor.z + dz;
            double floor = trace(actor.x, actor.y, actor.z, x, z, radius, height, emitter.ground, actor);
            if (!Double.isFinite(floor)) continue;
            actor.fx = x;
            actor.fy = floor;
            actor.fz = z;
            transition(actor, time, length / dt);
            actor.toYaw = actor.fromYaw;
            actor.crowdWait = 0;
            return;
        }
    }

    /** Last-stage sweep prevents player/separation offsets from pushing a ghost through a wall. */
    private static void display(Agent a,double time){
        if(!a.displayed){a.renderX=a.fx;a.renderY=a.fy;a.renderZ=a.fz;a.renderYaw=a.yaw;a.displayed=true;}
        double previousX=a.renderX,previousZ=a.renderZ;
        if(a.trackCount>0){
            double t=Math.max(0,Math.min(1,(time-a.transitionStart)/a.transitionDuration));
            double distance=a.lengths[a.trackCount-1]*t;int segment=1;
            while(segment<a.trackCount-1&&a.lengths[segment]<distance)segment++;
            int from=(segment-1)*3,to=segment*3;double span=a.lengths[segment]-a.lengths[segment-1];
            double u=span<1e-9?1:(distance-a.lengths[segment-1])/span;u=Math.max(0,Math.min(1,u));
            a.renderX=a.track[from]+(a.track[to]-a.track[from])*u;
            a.renderY=a.track[from+1]+(a.track[to+1]-a.track[from+1])*u;
            a.renderZ=a.track[from+2]+(a.track[to+2]-a.track[from+2])*u;
            if(!a.facingPlayer)a.renderYaw=a.fromYaw+(a.toYaw-a.fromYaw)*t;
        }
        if(!a.facingPlayer&&a.lookDuration>0){double t=Math.max(0,Math.min(1,(time-a.lookStart)/a.lookDuration));double eased=t*t*(3-2*t);a.renderYaw=a.lookFrom+(a.lookTo-a.lookFrom)*eased;}
        double moved=Math.hypot(a.renderX-previousX,a.renderZ-previousZ);
        double dt=Double.isNaN(a.clock)?0:Math.max(0,Math.min(.1,time-a.clock));
        if (a.facingPlayer && dt > 0) {
            double dx = a.playerX - a.renderX, dz = a.playerZ - a.renderZ;
            if (dx * dx + dz * dz > 1e-6) a.renderYaw = CrowdFlow.rotate(a.renderYaw, Math.atan2(dx, dz), 10 * dt);
        }
        if (dt > 1e-6) {
            double speed = moved / dt;
            double target = Math.min(1, speed);
            double running = a.floating || a.falling || a.stepMotion ? 0 : a.runEffort * Math.min(1, speed / 2);
            double blend = 1 - Math.exp(-dt * 15);
            a.move += (target - a.move) * blend;
            a.runBlend += (running - a.runBlend) * blend;
        }
        double stride = moved * Math.PI * 2 / (1.25 + .5 * a.runBlend);
        boolean steppingBackward = a.facingPlayer && (a.playerX - previousX) * (a.renderX - previousX)
                + (a.playerZ - previousZ) * (a.renderZ - previousZ) < -1e-7;
        a.gait += steppingBackward ? -stride : stride;
        a.footstepPhase += stride;
        if (WorldSystem.footsteps && a.active && !a.hidden && !a.falling && !a.floating
                && a.footstepPhase >= Math.PI) {
            CrowdFootsteps.play(world, a.renderX, a.renderY, a.renderZ);
        }
        if (a.footstepPhase >= Math.PI) a.footstepPhase %= Math.PI;
        a.clock=time;
    }
    private static void transition(Agent a,double time,double speed){
        a.trackCount = a.scratchCount;
        if (a.track == null || a.track.length < a.trackCount * 3) {
            int capacity = Math.max(4, Integer.highestOneBit(a.trackCount - 1) << 1);
            a.track = new double[capacity * 3];
            a.lengths = new double[capacity];
        }
        System.arraycopy(SWEEP, 0, a.track, 0, a.trackCount * 3);
        a.lengths[0]=0;a.stepMotion=false;double horizontal=0;
        for(int i=1;i<a.trackCount;i++){
            int k=i*3;double dx=a.track[k]-a.track[k-3],dy=a.track[k+1]-a.track[k-2],dz=a.track[k+2]-a.track[k-1];
            horizontal+=Math.hypot(dx,dz);a.lengths[i]=a.lengths[i-1]+Math.sqrt(dx*dx+dy*dy+dz*dz);a.stepMotion|=Math.abs(dy)>.001;
        }
        a.transitionStart=time;a.transitionDuration=a.stepMotion?.25:Math.max(.06,Math.min(.35,horizontal/Math.max(.1,speed)));
        a.fromYaw=a.renderYaw;double yaw=horizontal>.005?Math.atan2(a.track[(a.trackCount-1)*3]-a.track[0],a.track[(a.trackCount-1)*3+2]-a.track[2]):a.renderYaw;
        a.toYaw=CrowdFlow.rotate(a.fromYaw,yaw,3.5*a.transitionDuration);
    }
    public static double[] resolve(Minecraft mc, CrowdData.Emitter e, CrowdSampler.Ghost ghost, double x, double y, double z) {
        if (!WorldSystem.enabled || mc.level == null) return null;
        Agent actor = group(e).agents.get(ghost.idx());
        if (actor == null || actor.hidden || !CrowdBounds.inside(e, actor.renderX, actor.renderZ, radius(ghost))) return null;
        actor.output[0] = actor.renderX;
        actor.output[1] = actor.renderY;
        actor.output[2] = actor.renderZ;
        return actor.output;
    }

    public static CrowdSampler.Ghost animated(CrowdData.Emitter emitter, CrowdSampler.Ghost original) {
        return original;
    }

    /** The legacy renderer links this method, but movement now resolves real body positions. */
    public static void separate(List<CrowdSampler.Ghost> list, double spacing, double[] outX, double[] outZ) {
        Arrays.fill(outX, 0);
        Arrays.fill(outZ, 0);
    }
}
