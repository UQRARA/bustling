package dev.bustling.mixin;

import dev.bustling.ToolItems;
import it.unimi.dsi.fastutil.objects.Object2IntFunction;
import net.irisshaders.iris.shaderpack.materialmap.NamespacedId;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Optional Iris shaderpack integration (gated by BustlingMixinPlugin):
 * Reports the District Tool (carried on heart_of_the_sea) as minecraft:lantern (lightValue=15, warm lantern RGB)
 * so Complementary / Euphoria / BSL / Bliss / Photon render native GPU lantern dynamic light in mainhand &amp; offhand.
 */
@Mixin(targets = "net.irisshaders.iris.uniforms.IdMapUniforms$HeldItemSupplier", remap = false)
abstract class IrisHeldLightMixin {
    @Unique
    private static NamespacedId bustling$lanternId;
    @Unique
    private static Vector3f bustling$lanternColor;

    @Shadow @Final private InteractionHand hand;
    @Shadow @Final private Object2IntFunction<NamespacedId> itemIdMap;
    @Shadow @Final private boolean applyOldHandLight;
    @Shadow private int intID;
    @Shadow private int lightValue;
    @Shadow private Vector3f lightColor;

    @Inject(method = "update", at = @At("TAIL"))
    private void bustling$districtToolLanternLight(CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        ItemStack held = player.getItemInHand(this.hand);
        if (ToolItems.isDistrict(held)) {
            if (bustling$lanternId == null) bustling$lanternId = new NamespacedId("minecraft", "lantern");
            if (bustling$lanternColor == null) bustling$lanternColor = new Vector3f(1.0f, 0.74f, 0.36f);
            this.intID = this.itemIdMap.applyAsInt(bustling$lanternId);
            this.lightValue = 15;
            this.lightColor = bustling$lanternColor;
            return;
        }
        if (this.applyOldHandLight && this.hand == InteractionHand.MAIN_HAND && this.lightValue < 15) {
            ItemStack offhand = player.getItemInHand(InteractionHand.OFF_HAND);
            if (ToolItems.isDistrict(offhand)) {
                if (bustling$lanternId == null) bustling$lanternId = new NamespacedId("minecraft", "lantern");
                if (bustling$lanternColor == null) bustling$lanternColor = new Vector3f(1.0f, 0.74f, 0.36f);
                this.lightValue = 15;
                this.lightColor = bustling$lanternColor;
                if (this.intID <= 0) {
                    this.intID = this.itemIdMap.applyAsInt(bustling$lanternId);
                }
            }
        }
    }
}
