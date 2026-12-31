package dev.bustling.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.bustling.ToolModels;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin({BlockRenderDispatcher.class})
public abstract class DeviceModelMixin {
   @Redirect(
      method = {"renderBatched(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;ZLnet/minecraft/util/RandomSource;Lnet/minecraftforge/client/model/data/ModelData;Lnet/minecraft/client/renderer/RenderType;)V"},
      require = 1,
      at = @At(
         value = "INVOKE",
         target = "Lnet/minecraft/client/renderer/block/BlockRenderDispatcher;getBlockModel(Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/client/resources/model/BakedModel;"
      )
   )
   private BakedModel bustling$useDeviceModel(
      BlockRenderDispatcher var1,
      BlockState var2,
      BlockState var3,
      BlockPos var4,
      BlockAndTintGetter var5,
      PoseStack var6,
      VertexConsumer var7,
      boolean var8,
      RandomSource var9,
      ModelData var10,
      RenderType var11
   ) {
      BakedModel original = var1.getBlockModel(var2);
      if (!var3.is(Blocks.SPAWNER)) return original;
      BakedModel chosen = ToolModels.chooseDevice(original, var5, var4, var10);
      return chosen == null ? original : chosen;
   }
}
