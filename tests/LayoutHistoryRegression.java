package dev.bustling;

import java.util.ArrayList;
import java.util.List;

public final class LayoutHistoryRegression {
    public static void main(String[] args) {
        var first = new CrowdData.Emitter("history-strip", "line");
        first.path = new ArrayList<>(List.of(new double[]{.5,64,.5}));
        LayoutHistory.reset();
        LayoutHistory.mark(LayoutHistory.cursor(LayoutHistory.Editor.MAP, first, false, false));
        LayoutHistory.record();
        first.path.add(new double[]{4.5,64,.5});
        CrowdData.EMITTERS.add(first);
        LayoutHistory.mark(LayoutHistory.cursor(LayoutHistory.Editor.MAP, first, true, false));
        LayoutHistory.record();

        var other = new CrowdData.Emitter("remote-other", "region");
        other.dim = "minecraft:the_nether";
        CrowdData.EMITTERS.add(other);
        LayoutHistory.sync();
        var undo = LayoutHistory.step(first.dim, false);
        require(undo.status() == LayoutHistory.Status.APPLIED && CrowdData.EMITTERS.equals(List.of(other)));
        require(undo.cursor().privateDraft() != null && undo.cursor().resolve().path.size() == 1);
        require(LayoutHistory.step(first.dim, false).status() == LayoutHistory.Status.APPLIED);
        require(LayoutHistory.step(other.dim, false).status() == LayoutHistory.Status.EMPTY);
        require(LayoutHistory.step(first.dim, true).cursor().resolve().path.size() == 1);
        require(LayoutHistory.step(first.dim, true).cursor().resolve().path.size() == 2);

        CrowdData.EMITTERS.getLast().density = 42;
        LayoutHistory.sync();
        require(LayoutHistory.step(first.dim, false).status() == LayoutHistory.Status.CONFLICT);
        require(CrowdData.EMITTERS.getLast().density == 42);

        CrowdData.EMITTERS.clear();
        LayoutHistory.reset();
        var earlier = new CrowdData.Emitter("earlier", "region");
        var later = new CrowdData.Emitter("later", "region");
        CrowdData.EMITTERS.add(earlier);
        LayoutHistory.record();
        CrowdData.EMITTERS.add(later);
        LayoutHistory.record();
        later.density = 59;
        LayoutHistory.sync();
        require(LayoutHistory.step(earlier.dim, false).status() == LayoutHistory.Status.CONFLICT);
        require(LayoutHistory.step(earlier.dim, false).status() == LayoutHistory.Status.APPLIED);
        require(CrowdData.EMITTERS.equals(List.of(later)) && later.density == 59);

        var area = new PlannerLayout(first.dim, false);
        area.closed = false;
        area.add(0, new double[]{5.5, 64, 5.5});
        var recovered = new PlannerLayout(area.preview(), false);
        require(!recovered.closed && recovered.nodes.size() == 1 && recovered.dirty());

        var clip = PlannerDashes.clip(-100, 2, 100, 2, 0, 0, 10, 10);
        var dashes = new ArrayList<double[]>();
        PlannerDashes.emit(clip, 200, 0, 4, 2, (from, to) -> dashes.add(new double[]{from, to}));
        require(dashes.size() == 3 && dashes.getFirst()[0] == .5);
        dashes.clear();
        PlannerDashes.emit(clip, 200, 1, 4, 2, (from, to) -> dashes.add(new double[]{from, to}));
        require(dashes.size() == 3 && dashes.getFirst()[1] < .51);
        var high = PlannerDashes.clipHeight(new PlannerDashes.Range(0, 1), -30_000_000, 30_000_000, -64, 64);
        require((high.end() - high.start()) * 60_000_000 < 128.01);
        System.out.println("Layout history, draft cursors and clipped dash regressions passed");
    }

    private static void require(boolean passed) {
        if (!passed) throw new AssertionError();
    }
}
