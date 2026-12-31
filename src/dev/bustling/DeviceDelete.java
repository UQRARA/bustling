package dev.bustling;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

public final class DeviceDelete {
    private DeviceDelete() {}

    public static boolean tryDelete(Vec3 hit) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null) return false;
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        String dim = level.dimension().location().toString();
        Vec3 eye = player.getEyePosition();
        Vec3 dir = player.getViewVector(1.0f);
        CrowdData.Emitter target = DiffuserClient.target(dim, eye, dir, hit);
        if (target == null) {
            target = SoundDeviceClient.target(dim, eye, dir, hit);
        }
        if (target == null) return false;
        ClientCrowdStore.removeDevice(target.id);
        return true;
    }
}
