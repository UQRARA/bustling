package dev.bustling;

import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Comprehensive regression tests for beta1 + beta2 audit fixes (works on both SRG and Intermediary). */
public final class VerifyBeta2Test {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
        System.out.println("  [PASS] " + msg);
    }

    public static void main(String[] args) throws Exception {
        String loader = args.length > 0 ? args[0] : "forge";
        System.out.println("=== Beta2 Regression Test (" + loader + ") ===");

        Class<?> bindingsCls = Class.forName("dev.bustling.YsmClientModels$Bindings");
        byte[] bytes = bindingsCls.getResourceAsStream("/dev/bustling/YsmClientModels$Bindings.class").readAllBytes();
        String ascii = new String(bytes, StandardCharsets.ISO_8859_1);
        ClassLoader cl = VerifyBeta2Test.class.getClassLoader();

        Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        sun.misc.Unsafe unsafe = (sun.misc.Unsafe) unsafeField.get(null);

        // P1-02: Verify ClientCrowdStore refreshNeeded / backoff state machine fields & method exist on BOTH loaders
        Class<?> ccs = Class.forName("dev.bustling.ClientCrowdStore", false, cl);
        Field fNeeded = ccs.getDeclaredField("refreshNeeded");
        Field fSent = ccs.getDeclaredField("refreshSentAt");
        Field fRetry = ccs.getDeclaredField("nextRefreshRetryAt");
        Field fFails = ccs.getDeclaredField("refreshFailures");
        Method mTry = ccs.getDeclaredMethod("trySendRefresh", long.class);
        check(fNeeded.getType() == boolean.class && fSent.getType() == long.class
                && fRetry.getType() == long.class && fFails.getType() == int.class
                && mTry.getReturnType() == void.class,
                loader + " ClientCrowdStore separates refreshNeeded / refreshSentAt / backoff retry");

        if ("forge".equals(loader)) {
            check(ascii.contains("O0OooOo0oOOoOoOoOooO000o"),
                    "Forge Bindings references client animatable capability O0OooOo0oOOoOoOoOooO000o");
            check(ascii.contains("o0OOO0o0o0OOo000oO00o00O") && !ascii.contains("oooooooOOoOOoO00OooOo00O"),
                    "Forge Bindings references client animatable type o0OOO0o0o0OOo000oO00o00O");

            Class<?> capProvider = Class.forName("com.elfmcys.yesstevemodel.O0OooOo0oOOoOoOoOooO000o", false, cl);
            Field capField = capProvider.getField("Oo0Oo0o00O00Oo0OOoOOoooo");
            check(capField.getType().getName().equals("net.minecraftforge.common.capabilities.Capability"),
                    "Forge YSM client animatable field is Capability");
            Class<?> animCls = Class.forName("com.elfmcys.yesstevemodel.o0OOO0o0o0OOo000oO00o00O", false, cl);
            Method select = animCls.getMethod("Oo0Oo0o00O00Oo0OOoOOoooo", String.class, String.class);
            check(select.getReturnType() == void.class
                    && "com.elfmcys.yesstevemodel.o0O0oOooOo0OoOo0oOo00O00".equals(select.getDeclaringClass().getName()),
                    "Forge YSM client animatable select(String, String) resolves cleanly");

            Class<?> dcmCls = Class.forName("dev.bustling.DeviceCarrierModel");
            Class<?> bakedModelCls = Class.forName("net.minecraft.client.resources.model.BakedModel");
            Class<?> modelDataCls = Class.forName("net.minecraftforge.client.model.data.ModelData");
            Constructor<?> ctor = dcmCls.getDeclaredConstructor(bakedModelCls, bakedModelCls);
            ctor.setAccessible(true);
            Object dcm = ctor.newInstance(null, null);
            Method modelFor = dcmCls.getDeclaredMethod("modelFor", modelDataCls);
            modelFor.setAccessible(true);
            check(modelFor.invoke(dcm, new Object[]{null}) == null,
                    "Forge DeviceCarrierModel.modelFor(null) returns null without NPE");
        } else {
            check(ascii.contains("ooO0OOoo0o0OoO00oOO0o0o0") && !ascii.contains("o0OO00OoOo0oOoOOo0OOOO00"),
                    "Fabric Bindings references client animatable type ooO0OOoo0o0OoO00oOO0o0o0");
            check(ascii.contains("o00O00o0Oo0O0oOO00oOOOO0"),
                    "Fabric Bindings references client animatable getter o00O00o0Oo0O0oOO00oOOOO0");
            Class<?> provider = Class.forName("com.elfmcys.yesstevemodel.OOOOo00O0OOOOooO0o00OooO", false, cl);
            Method attached = provider.getMethod("o00O00o0Oo0O0oOO00oOOOO0");
            check(java.util.Optional.class.isAssignableFrom(attached.getReturnType()),
                    "Fabric YSM provider.o00O00o0Oo0O0oOO00oOOOO0() returns Optional");
            Class<?> animCls = Class.forName("com.elfmcys.yesstevemodel.ooO0OOoo0o0OoO00oOO0o0o0", false, cl);
            Method select = animCls.getMethod("OoOo0OooO0OOO0Oo00000o00", String.class, String.class);
            check(select.getReturnType() == void.class
                    && "com.elfmcys.yesstevemodel.ooO0ooooOo0000O00000Oo0O".equals(select.getDeclaringClass().getName()),
                    "Fabric YSM client animatable select(String, String) resolves cleanly");

            // P0-01 + P1-01: FabricPackets REGISTER/UNREGISTER safety with uninitialized ServerGamePacketListenerImpl (addon==null!)
            Class<?> fp = Class.forName("dev.bustling.FabricPackets");
            Class<?> rlCls = Class.forName("net.minecraft.class_2960"); // ResourceLocation
            Class<?> handlerCls = Class.forName("net.minecraft.class_3244"); // ServerGamePacketListenerImpl
            Object dummyHandler = unsafe.allocateInstance(handlerCls); // addon & player fields are all null!

            Method markChange = fp.getDeclaredMethod("markChannelChange", handlerCls, boolean.class);
            Method onDisc = fp.getDeclaredMethod("onPlayerDisconnect", handlerCls);
            Method onStopped = fp.getDeclaredMethod("onServerStopped");
            Method affects = fp.getDeclaredMethod("affectsFeatures", List.class);
            markChange.setAccessible(true);
            onDisc.setAccessible(true);
            onStopped.setAccessible(true);
            affects.setAccessible(true);

            // Simulate S2CPlayChannelEvents.REGISTER firing inside ServerPlayNetworkAddon.<init> (addon == null!)
            markChange.invoke(null, dummyHandler, true);
            markChange.invoke(null, dummyHandler, false); // coalesce in same tick: forceFeatures must remain true!
            Field pendingField = fp.getDeclaredField("PENDING_ANNOUNCE");
            pendingField.setAccessible(true);
            java.util.Map<?, ?> pending = (java.util.Map<?, ?>) pendingField.get(null);
            check(Boolean.TRUE.equals(pending.get(dummyHandler)),
                    "P0-01: markChannelChange succeeds with null addon/player & preserves forceFeatures=true on coalesce");
            onDisc.invoke(null, dummyHandler);
            check(!pending.containsKey(dummyHandler),
                    "P0-01: onPlayerDisconnect cleans pending entry");
            onStopped.invoke(null);

            // P1-01: affectsFeatures covers all 4 channels and rejects unrelated channel
            Object rlFeatures = fp.getDeclaredField("FEATURES").get(null);
            Object rlPower = Class.forName("dev.bustling.DiffuserPowerPayload").getField("TYPE").get(null);
            Object rlCompState = Class.forName("dev.bustling.LayoutPayloads$ServerComputeState").getDeclaredField("TYPE").get(null);
            Object rlCompSync = Class.forName("dev.bustling.LayoutPayloads$CrowdComputeSync").getDeclaredField("TYPE").get(null);
            Method typeId = rlPower.getClass().getDeclaredMethod("id");
            typeId.setAccessible(true);
            Object unrelated = rlCls.getConstructor(String.class, String.class).newInstance("bustling", "unrelated_channel");
            check((Boolean) affects.invoke(null, List.of(rlFeatures)), "P1-01: affectsFeatures matches capabilities_v1");
            check((Boolean) affects.invoke(null, List.of(typeId.invoke(rlPower))), "P1-01: affectsFeatures matches diffuser_power");
            check((Boolean) affects.invoke(null, List.of(typeId.invoke(rlCompState))), "P1-01: affectsFeatures matches server_compute_state");
            check((Boolean) affects.invoke(null, List.of(typeId.invoke(rlCompSync))), "P1-01: affectsFeatures matches crowd_compute_sync");
            check(!(Boolean) affects.invoke(null, List.of(unrelated)), "P1-01: affectsFeatures ignores unrelated channels");

            // Client capability state machine checks
            Class<?> fpClient = Class.forName("dev.bustling.FabricPackets$Client");
            Class<?> connCls = Class.forName("net.minecraft.class_634");
            Method clear = fpClient.getDeclaredMethod("clearFeatures");
            Method noteCompute = fpClient.getDeclaredMethod("noteCompute", connCls);
            Method notePower = fpClient.getDeclaredMethod("notePower", connCls);
            Method computeAvail = fpClient.getDeclaredMethod("computeAvailable", connCls);
            Method powerAvail = fpClient.getDeclaredMethod("powerAvailable", connCls);
            clear.setAccessible(true); noteCompute.setAccessible(true); notePower.setAccessible(true);
            computeAvail.setAccessible(true); powerAvail.setAccessible(true);

            clear.invoke(null);
            Object conn1 = unsafe.allocateInstance(connCls);
            Object conn2 = unsafe.allocateInstance(connCls);
            noteCompute.invoke(null, conn1);
            check((Boolean) computeAvail.invoke(null, conn1) && (Boolean) powerAvail.invoke(null, conn1),
                    "Legacy fix2 server noteCompute enables compute + power");
            notePower.invoke(null, conn2);
            check((Boolean) powerAvail.invoke(null, conn2) && !(Boolean) computeAvail.invoke(null, conn2),
                    "Legacy server notePower enables power only");
            Field explicitField = fpClient.getDeclaredField("explicit");
            Field flagsField = fpClient.getDeclaredField("flags");
            explicitField.setAccessible(true); flagsField.setAccessible(true);
            flagsField.setInt(null, 2); explicitField.setBoolean(null, true);
            noteCompute.invoke(null, conn2);
            check((Boolean) computeAvail.invoke(null, conn2) && !(Boolean) powerAvail.invoke(null, conn2),
                    "Explicit capabilities_v1 mask preserved against fallback heuristics");
            clear.invoke(null);

            // P2-01: Bootstrap & verify preventSpawnTree null-safety
            Class.forName("net.minecraft.class_155").getMethod("method_36208").invoke(null);
            Class.forName("net.minecraft.class_2966").getMethod("method_12851").invoke(null);
            Class<?> scc = Class.forName("dev.bustling.ServerCrowdCompute");
            Class<?> slaCls = Class.forName("net.minecraft.class_5425");
            Class<?> entCls = Class.forName("net.minecraft.class_1297");
            Class<?> mstCls = Class.forName("net.minecraft.class_3730");
            Method preventTree = scc.getMethod("preventSpawnTree", slaCls, entCls, mstCls);
            Method discardBlocked = scc.getMethod("discardBlockedEntity", entCls);
            check(!(Boolean) preventTree.invoke(null, null, null, null),
                    "Fabric ServerCrowdCompute.preventSpawnTree(null) safe");
            discardBlocked.invoke(null, new Object[]{null});
            check(true, "Fabric ServerCrowdCompute.discardBlockedEntity(null) safe");
        }
        System.out.println("ALL BETA2 REGRESSION CHECKS PASSED (" + loader + ")!");
    }
}
