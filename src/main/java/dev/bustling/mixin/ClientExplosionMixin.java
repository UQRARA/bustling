package dev.bustling.mixin;

import dev.bustling.CrowdRagdolls;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Forwards vanilla and modded client explosion packets into Bustling ragdoll/dismemberment combat. */
@Mixin(ClientPacketListener.class)
public abstract class ClientExplosionMixin {
    @Inject(method = "handleExplosion", at = @At("TAIL"))
    private void bustling$handleExplosion(ClientboundExplodePacket packet, CallbackInfo ci) {
        CrowdRagdolls.onClientExplosion(packet.getX(), packet.getY(), packet.getZ(), packet.getPower());
    }
}
