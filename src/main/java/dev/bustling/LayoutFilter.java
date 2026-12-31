package dev.bustling;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.stream.Collectors;

final class LayoutFilter {
   private static final EnumSet<LayoutFilter.Kind> HIDDEN = EnumSet.noneOf(LayoutFilter.Kind.class);

   private LayoutFilter() {
   }

   static boolean shows(LayoutFilter.Kind var0) {
      return !HIDDEN.contains(var0);
   }

   static boolean shows(CrowdData.Emitter var0) {
      return var0 == null
         ? false
         : shows(
            InfoPoints.isPoint(var0)
               ? LayoutFilter.Kind.POINT
               : (DiffuserData.isDiffuser(var0) ? LayoutFilter.Kind.DEVICE : (var0.isLine() ? LayoutFilter.Kind.PATH : LayoutFilter.Kind.AREA))
         );
   }

   static void toggle(LayoutFilter.Kind var0) {
      if (!HIDDEN.remove(var0)) {
         HIDDEN.add(var0);
      }

      WorldSystem.save();
   }

   static void reset() {
      HIDDEN.clear();
   }

   static void load(String var0) {
      List var1 = Arrays.asList(var0.split(","));
      HIDDEN.clear();
      Arrays.stream(LayoutFilter.Kind.values()).filter(var1x -> var1.contains(var1x.name())).forEach(HIDDEN::add);
   }

   static String hidden() {
      return HIDDEN.stream().map(Enum::name).collect(Collectors.joining(","));
   }

   static enum Kind {
      PATH("common.path", 46),
      AREA("common.area", 0),
      POINT("common.point", 47),
      DEVICE("common.device", 36);

      final String label;
      final int icon;

      private Kind(String var3, int var4) {
         this.label = var3;
         this.icon = var4;
      }
   }
}
