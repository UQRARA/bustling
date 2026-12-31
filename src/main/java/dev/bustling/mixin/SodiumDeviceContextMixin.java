package dev.bustling.mixin;

import dev.bustling.ToolModels;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Sodium 0.5 builds chunks through vanilla getQuads when no FRAPI backend is installed.
@Pseudo
@Mixin(targets="me.jellysquid.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderContext", remap=false)
abstract class SodiumDeviceContextMixin {
    @Shadow(remap=false) private BakedModel model;
    @Unique private static volatile boolean bustling$worldResolved;
    @Unique private static MethodHandle bustling$worldGetter;

    @Unique
    private BlockAndTintGetter bustling$world() {
        if (!bustling$worldResolved) {
            try {
                var m = this.getClass().getMethod("world");
                if (BlockAndTintGetter.class.isAssignableFrom(m.getReturnType())) {
                    bustling$worldGetter = MethodHandles.publicLookup().unreflect(m)
                            .asType(MethodType.methodType(BlockAndTintGetter.class, Object.class));
                }
            } catch (Throwable ignored) {
            } finally {
                bustling$worldResolved = true;
            }
        }
        MethodHandle getter = bustling$worldGetter;
        if (getter == null) return null;
        try {
            return (BlockAndTintGetter) getter.invokeExact((Object) this);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Inject(method="update", at=@At("RETURN"), remap=false, require=0)
    private void bustling$selectDevice(BlockPos pos, BlockPos origin, BlockState state,
                                       BakedModel incoming, long seed, CallbackInfo ci) {
        if (!state.is(Blocks.SPAWNER) || RendererAccess.INSTANCE.hasRenderer()) return;
        // Worker thread. Use the thread-safe WorldSlice and published snapshots, never query live chunks.
        BakedModel chosen = ToolModels.deviceModelAt(bustling$world(), pos);
        if (chosen != null) model = chosen;
    }
}
