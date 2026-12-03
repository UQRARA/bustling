package dev.bustling;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.ClipContext.Block;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult.Type;

public final class ClientOnly {
   private ClientOnly() {
   }

   public static Vec3 raycast(Player var0, double var1) {
      Minecraft var3 = Minecraft.getInstance();
      if (var0 != null && var3.level != null) {
         Vec3 var4 = var0.getEyePosition();
         Vec3 var5 = var4.add(var0.getViewVector(1.0F).scale(var1));
         BlockHitResult var6 = var3.level.clip(new ClipContext(var4, var5, Block.OUTLINE, Fluid.NONE, var0));
         if (var6.getType() != Type.BLOCK) {
            return null;
         } else {
            BlockPos var7 = var6.getBlockPos();
            return new Vec3(var7.getX() + 0.5, var6.getLocation().y, var7.getZ() + 0.5);
         }
      } else {
         return null;
      }
   }

   public static void place(Player var0) {
      Vec3 var1 = ToolAim.placementRay(var0, 70.0);
      Bustling.LOGGER.info("[Bustling][wand] 放置点={} 模式={}", var1, ToolConfig.mode);
      if (var1 != null) {
         if (ToolConfig.mode == ToolConfig.Mode.DELETE) {
            DeleteTool.handleAt(var1);
         } else {
            SelectionTool.handlePoint(var1);
         }
      } else {
         if (ToolConfig.mode == ToolConfig.Mode.PATH && SelectionTool.hasActivePath()) {
            SelectionTool.endPathWithFeedback();
         }
      }
   }

   public static void openToolPanel(Player var0) {
      if (!PolygonTool.closeOrOptions(var0)) {
         if (!DiffuserClient.openTarget(var0)) {
            if (SelectionTool.hasActivePath()) {
               SelectionTool.endPathWithFeedback();
            } else {
               if (var0 != null) {
                  Vec3 var1 = ToolAim.layoutRay(var0, 70.0);
                  if (var1 != null && DeleteTool.findAt(var1) != null) {
                     EditTool.selectAt(var1);
                  }
               }

               Minecraft.getInstance().setScreen(new ToolScreen());
            }
         }
      }
   }

   public static void openEditPanel(Player var0) {
      ToolParticles.scan();
      if (!DiffuserClient.openEditTarget(var0)) {
         EditTool.selectMode = false;
         EditTool.groundMode = false;
         Vec3 var1 = ToolAim.layoutRay(var0, 70.0);
         if (var1 != null) {
            EditTool.selectAt(var1);
         }

         Minecraft.getInstance().setScreen(new EditScreen());
      }
   }

   public static String editTip() {
      CrowdData.Emitter var0 = EditTool.selected();
      return EditTool.selectMode ? "选取模式：左键添加 / Shift+左键移除" : (var0 == null ? "未选中" : "选中：" + var0.id);
   }

   public static String copyTip() {
      return "状态：" + CopyTool.stateText();
   }
}
