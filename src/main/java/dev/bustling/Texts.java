package dev.bustling;

import java.lang.invoke.CallSite;
import java.lang.invoke.ConstantCallSite;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.MethodHandles.Lookup;
import net.minecraft.locale.Language;

public final class Texts {
   private Texts() {
   }

   public static String tr(String var0) {
      return Language.getInstance().getOrDefault("bustling." + var0);
   }

   public static CallSite legacyFormat(Lookup var0, String var1, MethodType var2, String var3) throws NoSuchMethodException, IllegalAccessException {
      MethodHandle var4 = MethodHandles.lookup().findStatic(Texts.class, "tr", MethodType.methodType(String.class, String.class, Object[].class));
      return new ConstantCallSite(var4.bindTo(var3).asCollector(Object[].class, var2.parameterCount()).asType(var2));
   }

   public static String tr(String var0, Object... var1) {
      return ClientOps.tr(var0, var1);
   }

   static final class ClientOps {
      public static String tr(String var0, Object... var1) {
         return net.minecraft.client.resources.language.I18n.get("bustling." + var0, var1);
      }
   }
}
