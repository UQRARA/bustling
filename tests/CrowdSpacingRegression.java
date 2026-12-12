package dev.bustling;

import java.util.ArrayList;

public final class CrowdSpacingRegression {
    public static void main(String[] args) {
        var grid = new CrowdSpacing();
        var actor = new CrowdSpacing.Body(1);
        var neighbor = new CrowdSpacing.Body(2);
        var upperFloor = new CrowdSpacing.Body(3);
        var nearby = new ArrayList<CrowdSpacing.Body>();
        grid.add(actor, 0, 0, 0, .30, 1.875, 0, 0);
        grid.add(neighbor, .9, 0, 0, .30, 1.875, .9, 0);
        grid.add(upperFloor, 0, 2, 0, .30, 1.875, 0, 0);
        grid.nearby(actor, 0, 0, 0, nearby);
        require(nearby.size() == 1 && nearby.getFirst() == neighbor, "ignore self and separated floors");
        require(CrowdSpacing.permits(actor, nearby, 0, 0, .27, 0), "comfort padding allows close contact without overlap");
        require(!CrowdSpacing.permits(actor, nearby, 0, 0, .31, 0), "reject a step into a body");
        require(!CrowdSpacing.permits(actor, nearby, 0, 0, 1.70, 0), "reject crossing even with a clear endpoint");

        var newcomer = new CrowdSpacing.Body(4);
        newcomer.radius = .30;
        newcomer.height = 1.875;
        require(!grid.canPlace(newcomer, 1.2, 0, 0, nearby),
                "do not initialize a crowd actor on a neighbor");
        grid.nearby(actor, 0, 0, 0, nearby);
        grid.reserve(neighbor, .1, .9);
        require(!CrowdSpacing.permits(actor, nearby, 0, 0, .35, .65), "respect the neighbor's planned path");

        grid.clear();
        grid.add(actor, 0, 0, 0, .30, 1.875, 0, 0);
        grid.add(neighbor, 0, 0, 0, .30, 1.875, 0, 0);
        grid.nearby(actor, 0, 0, 0, nearby);
        double[] push = new double[2], otherPush = new double[2];
        CrowdSpacing.pressure(actor, nearby, 0, 0, push);
        grid.nearby(neighbor, 0, 0, 0, nearby);
        CrowdSpacing.pressure(neighbor, nearby, 0, 0, otherPush);
        require(Math.hypot(push[0], push[1]) > .1, "identical positions receive separation");
        require(Math.hypot(push[0] + otherPush[0], push[1] + otherPush[1]) < 1e-8, "contact forces oppose");
        grid.nearby(actor, 0, 0, 0, nearby);
        require(CrowdSpacing.permits(actor, nearby, 0, 0, push[0], push[1]), "existing overlap can separate");

        grid.clear();
        grid.add(actor, 2.18, 0, 0, .30, 1.875, 2.18, 0);
        grid.add(neighbor, 1.55, 0, 0, .30, 1.875, 1.55, 0);
        grid.nearby(actor, 2.18, 0, 0, nearby);
        require(CrowdSpacing.yieldForRetreat(actor, nearby, 2.18, 0, 0, 0, push), "outer neighbor recognizes a blocked exit");
        require(push[0] > 0 && Math.abs(push[1]) > push[0], "yielding is primarily sideways and stays outside the player ring");
        require(!CrowdSpacing.yieldForRetreat(actor, nearby, 2.18, 2, 0, 0, push), "actors clear of the exit keep their own route");

        grid.clear();
        grid.add(actor, 0, 0, 0, .30, 1.875, 0, 0);
        grid.add(neighbor, .6, 0, .5, .30, 1.875, .6, .5);
        grid.nearby(actor, 0, 0, 0, nearby);
        require(CrowdSpacing.approachSide(actor, nearby, 0, 0, 1, 0, 1) == -1, "a blocked actor prefers the open flank");
        grid.reserve(neighbor, .6, -.5);
        require(CrowdSpacing.approachSide(actor, nearby, 0, 0, 1, 0, -1) == 1, "packing respects neighbors' reserved steps");
        require(CrowdSpacing.approachSide(actor, java.util.List.of(), 0, 0, 1, 0, -1) == -1, "ties preserve the local direction");
        grid.clear();
        neighbor.formation = new Object();
        neighbor.cohesive = true;
        grid.add(actor, 0, 0, 0, .30, 1.875, 0, 0);
        grid.add(neighbor, 0, 0, -1.3, .30, 1.875, 0, -1.12);
        grid.nearby(actor, 0, 0, 0, .9, nearby);
        var yield = CrowdSpacing.yieldForFormation(actor, nearby, 0, 0);
        require(yield != null && Math.abs(yield.dx()) > .9,
                "solo walkers step out of a formation lane before contact");
        grid.reserve(neighbor, 0, -1.3);
        neighbor.leader = true;
        neighbor.intentZ = 1;
        yield = CrowdSpacing.yieldForFormation(actor, nearby, 0, 0);
        require(yield != null && yield.forwardZ() > .9,
                "walkers clear a stationary leader's intended lane and can continue forward at a narrow door");
        require(CrowdSpacing.blocksStep(neighbor, actor, 0, -.62, 0, .20)
                        && !CrowdSpacing.blocksStep(neighbor, actor, 0, -.62, 0, -.20),
                "identify the actual blocking teammate without rejecting a step away");
        grid.clear();
        grid.add(actor, 0, 0, 0, .30, 1.875, 0, 0);
        grid.add(neighbor, .35, 0, 0, .30, 1.875, .35, 0);
        grid.nearby(actor, 0, 0, 0, nearby);
        require(CrowdSpacing.pressure(actor, nearby, 0, 0, push) > 0
                        && CrowdSpacing.pressure(actor, nearby, 0, 0, push, true) == 0
                        && Math.hypot(push[0], push[1]) == 0,
                "a fixed walker does not get dragged along by ordinary formation pressure");
        actor.formation = neighbor.formation;
        actor.cohesive = true;
        grid.nearby(actor, 0, 0, 0, .9, nearby);
        require(nearby.isEmpty(), "cohesive members keep their assigned clearance");
        actor.cohesive = false;
        grid.nearby(actor, 0, 0, 0, .9, nearby);
        require(nearby.contains(neighbor), "member rejoining a formation observes physical spacing");
        require(CrowdSpacing.yieldForFormation(actor, nearby, 0, 0) == null, "a formation member does not yield as a solo walker");
        grid.clear();
        grid.add(actor, 0, 0, 0, .30, 1.8, 0, 0);
        grid.add(neighbor, .46, 0, 0, .30, 1.8, .46, 0);
        require(!CrowdSpacing.blocksStep(actor, neighbor, 0, 0, .09, 0), "own members retain small shoulder clearance");
        actor.formation = new Object();
        require(CrowdSpacing.blocksStep(actor, neighbor, 0, 0, .09, 0), "two teams retain normal clearance");
        require(CrowdSpacing.clearsAlongside(actor, neighbor, 0, 0, .15, 0, .62, .39, .83),
                "a displaced walker clears the approaching member along the shared sweep");
        require(!CrowdSpacing.clearsAlongside(actor, neighbor, 0, 0, .15, 0, .46, 0, .83),
                "a stationary walker does not count as displaced");
        grid.clear();
        grid.add(actor, 0, 0, 0, .30, 1.8, 0, .2);
        grid.add(neighbor, 0, 0, 1.1, .30, 1.8, 0, 1.12);
        var flankBlocker = new CrowdSpacing.Body(5);
        grid.add(flankBlocker, 1.05, 0, .9, .30, 1.8, 1.05, .9);
        grid.nearby(actor, 0, 0, 0, 1.6, nearby);
        var traffic = new CrowdSpacing.Traffic();
        double overtake = traffic.steer(actor, nearby, 0, 0, 0, 1, 4.0, 1);
        require(overtake < -.25, "fast actor steers toward the less crowded side around a slower blocker");
        grid.reserve(neighbor, 0, 1.35);
        require(traffic.steer(actor, nearby, 0, 0, 0, 1, 2.5, 0) == 0,
                "do not swerve when the ahead neighbor is already moving faster away");
        var field = new CrowdFear.Field();
        var fear = new CrowdFear();
        field.add(-3,0,0);
        field.add(3,0,0);
        require(fear.react(field,10,0,Math.PI/2,false) && Math.abs(fear.dz()) > .99,
                "opposing sources must allow a lateral exit");
        double side = fear.dz();
        for (int t=11;t<=120;t++) {
            field.reset();
            field.add((t&1)==0 ? 3 : -3,0,0);
            boolean running = fear.react(field,t,0,Math.PI/2,false);
            if (t < 25) require(running && side == fear.dz(), "do not reverse between sites");
            if (t >= 85) require(!running, "continuous exposure must expire");
        }
        require(fear.react(field,170,0,0,true), "a new encounter after leaving can trigger fear");
        field.reset();
        field.add(12,0,0);
        field.add(1,5,0);
        require(!fear.react(field,171,0,0,true), "ignore distant sites and other floors");
        field.add(0,0,0);
        require(fear.react(field,230,0,0,true) && Double.isFinite(fear.dx()) && fear.dz() > .99,
                "coincident site must have a finite escape direction");

        traffic.begin(1,0,1.6);
        traffic.observe(1.7,0,-1.6,0,.6);
        double outbound = traffic.turn(0);
        traffic.begin(-1,0,1.6);
        traffic.observe(-1.7,0,1.6,0,.6);
        require(outbound > 0 && traffic.turn(0) > 0, "opposing flows choose the same relative side");
        traffic.begin(1,0,1.6);
        traffic.observe(.8,0,.1,0,.6);
        traffic.observe(.4,.65,0,0,.6);
        traffic.observe(.4,-.65,0,0,.6);
        require(traffic.turn(0)==0 && traffic.paceScale()<.5, "slow down between occupied flanks");
        System.out.println("PASS crowd body clearance, swept reservations, vertical layers, overlap recovery and player exit priority");
    }

    private static void require(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
