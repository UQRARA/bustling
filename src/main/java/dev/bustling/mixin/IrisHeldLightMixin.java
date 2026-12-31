package dev.bustling.mixin;

import dev.bustling.ToolItems;
import it.unimi.dsi.fastutil.objects.Object2IntFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="net.irisshaders.iris.uniforms.IdMapUniforms$HeldItemSupplier", remap=false)
abstract class IrisHeldLightMixin {
    @Shadow @Final private InteractionHand hand;
    @Shadow @Final private Object2IntFunction<Object> itemIdMap;
    @Shadow @Final private boolean applyOldHandLight;
    @Shadow private int intID;
    @Shadow private int lightValue;
    @Shadow private Vector3f lightColor;
    @Unique private static Object bustling$lantern;
    @Unique private static boolean bustling$checked;
    @Unique private static final Vector3f bustling$warm = new Vector3f(1, .74f, .36f);

    @Inject(method="update()V", at=@At("RETURN"), require=0, remap=false)
    private void bustling$lanternLight(CallbackInfo ci) {
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        boolean direct = ToolItems.isDistrict(player.getItemInHand(hand));
        if (!direct && !(applyOldHandLight && hand == InteractionHand.MAIN_HAND
                && lightValue < 15 && ToolItems.isDistrict(player.getOffhandItem()))) return;
        if (!bustling$checked) {
            bustling$checked = true;
            try {
                bustling$lantern = Class.forName("net.irisshaders.iris.shaderpack.materialmap.NamespacedId")
                        .getConstructor(String.class, String.class).newInstance("minecraft", "lantern");
            } catch (ReflectiveOperationException | LinkageError ignored) {
                // The scalar light and colour remain useful even without a material ID.
            }
        }
        if (bustling$lantern != null && itemIdMap != null && (direct || intID <= 0))
            intID = itemIdMap.applyAsInt(bustling$lantern);
        lightValue = 15;
        lightColor = bustling$warm;
    }
}
