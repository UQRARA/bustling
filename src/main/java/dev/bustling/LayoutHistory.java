package dev.bustling;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

final class LayoutHistory {
    enum Editor { MAP, PATH }
    enum Status { APPLIED, EMPTY, CONFLICT }
    record Cursor(Editor editor, CrowdEdits.Key key, JsonObject privateDraft, boolean reverse) {
        CrowdData.Emitter resolve() {
            if (privateDraft != null) return GSON.fromJson(privateDraft, CrowdData.Emitter.class);
            for (var row : CrowdData.EMITTERS) if (key.equals(CrowdEdits.key(row))) return row;
            return null;
        }
    }
    record Result(Status status, Cursor cursor) {}
    private record Entry(List<CrowdEdits.Change> changes, Cursor before, Cursor after) {}
    private static final class Steps {
        final ArrayDeque<Entry> undo = new ArrayDeque<>();
        final ArrayDeque<Entry> redo = new ArrayDeque<>();
    }

    private static final int LIMIT = 80;
    private static final Gson GSON = new Gson();
    private static final Map<String, Steps> WORLDS = new LinkedHashMap<>();
    private static Map<CrowdEdits.Key, JsonObject> baseline = Map.of();
    private static Cursor before, cursor;
    private static boolean replaying;

    private LayoutHistory() {}

    static Cursor cursor(Editor editor, CrowdData.Emitter row, boolean saved, boolean reverse) {
        return row == null ? null : new Cursor(editor, CrowdEdits.key(row), saved ? null : CrowdEdits.value(row), reverse);
    }

    static void mark(Cursor next) { cursor = next; }
    static void anchor(Cursor next) { before = cursor = next; }

    static void reset() {
        WORLDS.clear();
        baseline = Map.of();
        anchor(null);
    }

    static void sync() { sync(CrowdEdits.values(CrowdData.EMITTERS)); }

    static void sync(Map<CrowdEdits.Key, JsonObject> current) { baseline = current; }

    static Map<CrowdEdits.Key, JsonObject> record() {
        var current = CrowdEdits.values(CrowdData.EMITTERS);
        if (!replaying) {
            var byDimension = new LinkedHashMap<String, List<CrowdEdits.Change>>();
            var keys = new LinkedHashSet<>(baseline.keySet());
            keys.addAll(current.keySet());
            for (var key : keys) {
                JsonObject old = baseline.get(key), now = current.get(key);
                if (Objects.equals(old, now) || key.id().startsWith("diffuser:") && (old == null || now == null)) continue;
                byDimension.computeIfAbsent(key.dimension(), ignored -> new ArrayList<>()).add(new CrowdEdits.Change(key, old, now));
            }
            if (!Objects.equals(cursor, before)) {
                Cursor touched = cursor == null ? before : cursor;
                byDimension.computeIfAbsent(touched.key.dimension(), ignored -> new ArrayList<>());
            }
            byDimension.forEach((dimension, changes) -> {
                var steps = WORLDS.computeIfAbsent(dimension, ignored -> new Steps());
                steps.undo.addLast(new Entry(changes, inDimension(before, dimension), inDimension(cursor, dimension)));
                if (steps.undo.size() > LIMIT) steps.undo.removeFirst();
                steps.redo.clear();
            });
        }
        baseline = current;
        before = cursor;
        return current;
    }

    private static Cursor inDimension(Cursor cursor, String dimension) {
        return cursor != null && dimension.equals(cursor.key.dimension()) ? cursor : null;
    }

    static Result step(String dimension, boolean forward) {
        Steps steps = WORLDS.get(dimension);
        if (steps == null) return new Result(Status.EMPTY, null);
        var source = forward ? steps.redo : steps.undo;
        if (source.isEmpty()) return new Result(Status.EMPTY, null);
        var target = forward ? steps.undo : steps.redo;
        Entry entry = ForgeJdk.last(source);
        Cursor resultingCursor = forward ? entry.after : entry.before;
        Map<CrowdEdits.Key, CrowdData.Emitter> live = new LinkedHashMap<>();
        for (var row : CrowdData.EMITTERS) live.put(CrowdEdits.key(row), row);
        // A draft-only step must not reopen a private draft on top of another editor's saved layout.
        if (entry.changes.isEmpty() && resultingCursor != null && resultingCursor.privateDraft() != null
                && live.containsKey(resultingCursor.key())) {
            source.removeLast();
            return new Result(Status.CONFLICT, null);
        }
        var replacements = new ArrayList<CrowdData.Emitter>();
        for (var change : entry.changes) {
            JsonObject expected = forward ? change.before() : change.after();
            CrowdData.Emitter old = live.get(change.key());
            if (!Objects.equals(expected, CrowdEdits.value(old))) {
                source.removeLast();
                return new Result(Status.CONFLICT, null);
            }
            JsonObject updated = forward ? change.after() : change.before();
            var replacement = updated == null ? null : GSON.fromJson(updated, CrowdData.Emitter.class);
            if (replacement != null && old != null && DiffuserData.isDiffuser(old)) replacement.enabled = old.enabled;
            replacements.add(replacement);
        }

        for (int i = 0; i < entry.changes.size(); i++) {
            var old = live.get(entry.changes.get(i).key());
            var replacement = replacements.get(i);
            if (replacement == null) CrowdData.EMITTERS.remove(old);
            else if (old == null) CrowdData.EMITTERS.add(replacement);
            else CrowdData.EMITTERS.set(CrowdData.EMITTERS.indexOf(old), replacement);
        }
        source.removeLast();
        target.addLast(entry);
        anchor(resultingCursor);
        if (!entry.changes.isEmpty()) {
            replaying = true;
            try { CrowdData.save(); }
            finally { replaying = false; }
        } else sync();
        return new Result(Status.APPLIED, cursor);
    }

    static String message(Status status, boolean redo) {
        return switch (status) {
            case APPLIED -> Texts.tr(redo ? "history.redone" : "history.undone");
            case EMPTY -> Texts.tr(redo ? "history.no_redo" : "history.no_undo");
            case CONFLICT -> Texts.tr("history.conflict");
        };
    }
}
