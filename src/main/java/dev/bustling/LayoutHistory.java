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
   private static final int LIMIT = 80;
   private static final Gson GSON = new Gson();
   private static final Map<String, LayoutHistory.Steps> WORLDS = new LinkedHashMap<>();
   private static Map<CrowdEdits.Key, JsonObject> baseline = Map.of();
   private static LayoutHistory.Cursor before;
   private static LayoutHistory.Cursor cursor;
   private static boolean replaying;

   private LayoutHistory() {
   }

   static LayoutHistory.Cursor cursor(LayoutHistory.Editor var0, CrowdData.Emitter var1, boolean var2, boolean var3) {
      return var1 == null ? null : new LayoutHistory.Cursor(var0, CrowdEdits.key(var1), var2 ? null : CrowdEdits.value(var1), var3);
   }

   static void mark(LayoutHistory.Cursor var0) {
      cursor = var0;
   }

   static void anchor(LayoutHistory.Cursor var0) {
      cursor = var0;
      before = var0;
   }

   static void reset() {
      WORLDS.clear();
      baseline = Map.of();
      anchor(null);
   }

   static void sync() {
      sync(CrowdEdits.values(CrowdData.EMITTERS));
   }

   static void sync(Map<CrowdEdits.Key, JsonObject> var0) {
      baseline = var0;
   }

   static Map<CrowdEdits.Key, JsonObject> record() {
      Map var0 = CrowdEdits.values(CrowdData.EMITTERS);
      if (!replaying) {
         LinkedHashMap<String, List<CrowdEdits.Change>> var1 = new LinkedHashMap<>();
         LinkedHashSet<CrowdEdits.Key> var2 = new LinkedHashSet<>(baseline.keySet());
         var2.addAll(var0.keySet());

         for (CrowdEdits.Key var3 : var2) {
            JsonObject var5 = baseline.get(var3);
            JsonObject var6 = (JsonObject)var0.get(var3);
            if (!Objects.equals(var5, var6) && (!var3.id().startsWith("diffuser:") || var5 != null && var6 != null)) {
               var1.computeIfAbsent(var3.dimension(), var0x -> new ArrayList<>()).add(new CrowdEdits.Change(var3, var5, var6));
            }
         }

         if (!Objects.equals(cursor, before)) {
            LayoutHistory.Cursor var7 = cursor == null ? before : cursor;
            var1.computeIfAbsent(var7.key.dimension(), var0x -> new ArrayList<>());
         }

         var1.forEach((var0x, var1x) -> {
            LayoutHistory.Steps var2x = WORLDS.computeIfAbsent(var0x, var0xx -> new LayoutHistory.Steps());
            var2x.undo.addLast(new LayoutHistory.Entry((List<CrowdEdits.Change>)var1x, inDimension(before, var0x), inDimension(cursor, var0x)));
            if (var2x.undo.size() > 80) {
               Compat1201.removeFirst(var2x.undo);
            }

            var2x.redo.clear();
         });
      }

      baseline = var0;
      before = cursor;
      return var0;
   }

   private static LayoutHistory.Cursor inDimension(LayoutHistory.Cursor var0, String var1) {
      return var0 != null && var1.equals(var0.key.dimension()) ? var0 : null;
   }

   static LayoutHistory.Result step(String var0, boolean var1) {
      LayoutHistory.Steps var2 = WORLDS.get(var0);
      if (var2 == null) {
         return new LayoutHistory.Result(LayoutHistory.Status.EMPTY, null);
      } else {
         ArrayDeque var3 = var1 ? var2.redo : var2.undo;
         if (var3.isEmpty()) {
            return new LayoutHistory.Result(LayoutHistory.Status.EMPTY, null);
         } else {
            ArrayDeque var4 = var1 ? var2.undo : var2.redo;
            LayoutHistory.Entry var5 = (LayoutHistory.Entry)Compat1201.last(var3);
            LayoutHistory.Cursor var6 = var1 ? var5.after : var5.before;
            LinkedHashMap var7 = new LinkedHashMap();

            for (CrowdData.Emitter var8 : CrowdData.EMITTERS) {
               var7.put(CrowdEdits.key(var8), var8);
            }

            if (var5.changes.isEmpty() && var6 != null && var6.privateDraft() != null && var7.containsKey(var6.key())) {
               Compat1201.removeLast(var3);
               return new LayoutHistory.Result(LayoutHistory.Status.CONFLICT, null);
            } else {
               ArrayList var17 = new ArrayList();

               for (CrowdEdits.Change var18 : var5.changes) {
                  JsonObject var11 = var1 ? var18.before() : var18.after();
                  CrowdData.Emitter var12 = (CrowdData.Emitter)var7.get(var18.key());
                  if (!Objects.equals(var11, CrowdEdits.value(var12))) {
                     Compat1201.removeLast(var3);
                     return new LayoutHistory.Result(LayoutHistory.Status.CONFLICT, null);
                  }

                  JsonObject var13 = var1 ? var18.after() : var18.before();
                  CrowdData.Emitter var14 = var13 == null ? null : (CrowdData.Emitter)GSON.fromJson(var13, CrowdData.Emitter.class);
                  if (var14 != null && var12 != null && DiffuserData.isDiffuser(var12)) {
                     var14.enabled = var12.enabled;
                  }

                  var17.add(var14);
               }

               for (int var19 = 0; var19 < var5.changes.size(); var19++) {
                  CrowdData.Emitter var20 = (CrowdData.Emitter)var7.get(var5.changes.get(var19).key());
                  CrowdData.Emitter var21 = (CrowdData.Emitter)var17.get(var19);
                  if (var21 == null) {
                     CrowdData.EMITTERS.remove(var20);
                  } else if (var20 == null) {
                     CrowdData.EMITTERS.add(var21);
                  } else {
                     CrowdData.EMITTERS.set(CrowdData.EMITTERS.indexOf(var20), var21);
                  }
               }

               Compat1201.removeLast(var3);
               var4.addLast(var5);
               anchor(var6);
               if (!var5.changes.isEmpty()) {
                  replaying = true;

                  try {
                     CrowdData.save();
                  } finally {
                     replaying = false;
                  }
               } else {
                  sync();
               }

               return new LayoutHistory.Result(LayoutHistory.Status.APPLIED, cursor);
            }
         }
      }
   }

   static String message(LayoutHistory.Status var0, boolean var1) {
      return switch (var0) {
         case APPLIED -> Texts.tr(var1 ? "history.redone" : "history.undone");
         case EMPTY -> Texts.tr(var1 ? "history.no_redo" : "history.no_undo");
         case CONFLICT -> Texts.tr("history.conflict");
      };
   }

   record Cursor(LayoutHistory.Editor editor, CrowdEdits.Key key, JsonObject privateDraft, boolean reverse) {
      CrowdData.Emitter resolve() {
         if (this.privateDraft != null) {
            return (CrowdData.Emitter)LayoutHistory.GSON.fromJson(this.privateDraft, CrowdData.Emitter.class);
         } else {
            for (CrowdData.Emitter var1 : CrowdData.EMITTERS) {
               if (this.key.equals(CrowdEdits.key(var1))) {
                  return var1;
               }
            }

            return null;
         }
      }
   }

   static enum Editor {
      MAP,
      PATH;
   }

   private record Entry(List<CrowdEdits.Change> changes, LayoutHistory.Cursor before, LayoutHistory.Cursor after) {
   }

   record Result(LayoutHistory.Status status, LayoutHistory.Cursor cursor) {
   }

   static enum Status {
      APPLIED,
      EMPTY,
      CONFLICT;
   }

   private static final class Steps {
      final ArrayDeque<LayoutHistory.Entry> undo = new ArrayDeque<>();
      final ArrayDeque<LayoutHistory.Entry> redo = new ArrayDeque<>();
   }
}
