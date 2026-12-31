package dev.bustling.mixin;

import dev.bustling.CrowdRagdolls;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({ClientPacketListener.class})
public abstract class ClientExplosionMixin {
   @Inject(
      method = {"handleExplosion"},
      at = {@At("TAIL")}
   )
   private void bustling$handleExplosion(ClientboundExplodePacket var1, CallbackInfo var2) {
      CrowdRagdolls.onClientExplosion(var1.getX(), var1.getY(), var1.getZ(), var1.getPower());
   }
}
