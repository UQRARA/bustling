package dev.bustling;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.client.event.InputEvent.InteractionKeyMappingTriggered;
import net.minecraftforge.client.event.InputEvent.MouseScrollingEvent;
import net.minecraftforge.common.MinecraftForge;

public final class ClientInit {
   private ClientInit() {
   }

   public static void init(IEventBus var0) {
      CrowdData.reloadListener = () -> {
         SelectionTool.rebindAfterSync();
         EditTool.rebindAfterSync();
      };
      ToolHooks.openWandPanel = () -> {
         Minecraft var0x = Minecraft.getInstance();
         ClientOnly.openToolPanel(var0x.player);
      };
      ToolHooks.openEditPanel = () -> {
         Minecraft var0x = Minecraft.getInstance();
         ClientOnly.openEditPanel(var0x.player);
      };
      ToolHooks.paste = () -> {
         Minecraft var0x = Minecraft.getInstance();
         CopyTool.paste(var0x.player);
      };
      ToolHooks.copy = () -> {
         Minecraft var0x = Minecraft.getInstance();
         CopyTool.copy(var0x.player);
      };
      ToolHooks.wandTip = () -> ToolModeUi.currentLabel();
      ToolHooks.editTip = ClientOnly::editTip;
      ToolHooks.copyTip = ClientOnly::copyTip;
      CrowdData.load();
      ToolConfig.load();
      IEventBus var1 = MinecraftForge.EVENT_BUS;
      var1.addListener(CrowdRenderer::onRenderLevel);
      var1.addListener(SelectionRenderer::onRenderLevel);
      var1.addListener(AutoTest::onTick);
      var1.addListener(CrowdDemo::onTick);
      var1.addListener(DebugGive::onTick);
      var1.addListener(SelectionTool::onTick);
      var1.addListener(SelectionTool::onRenderGui);
      var1.addListener(SelectionTool::onRegisterCommands);
      var1.addListener(ClientInit::onInteraction);
      var1.addListener(ToolTips::onItemTooltip);
      var1.addListener(ClientInit::onScroll);
      WorldClient.registerBus(var0);
      WorldClient.install();
   }

   private static void onScroll(MouseScrollingEvent var0) {
      Minecraft var1 = Minecraft.getInstance();
      if (var1.screen == null && var1.player != null) {
         if (ToolItems.isRegion(var1.player.getMainHandItem())) {
            if (Screen.hasAltDown()) {
               double var2 = var0.getScrollDelta();
               if (var2 != 0.0) {
                  var0.setCanceled(true);
                  ToolConfig.Mode[] var4 = ToolConfig.Mode.values();
                  int var5 = ToolConfig.mode.ordinal();
                  if (var2 > 0.0) {
                     var5 = (var5 + 1) % var4.length;
                  } else {
                     var5 = (var5 - 1 + var4.length) % var4.length;
                  }

                  if (ToolConfig.mode == ToolConfig.Mode.PATH && var4[var5] != ToolConfig.Mode.PATH) {
                     SelectionTool.endPath();
                  }

                  ToolSounds.changeMode(var4[var5]);
                  ToolConfig.save();
                  ToolUi.flash();
               }
            }
         }
      }
   }

   private static void onInteraction(InteractionKeyMappingTriggered var0) {
      if (!PolygonTool.onUse(var0)) {
         Minecraft var1 = Minecraft.getInstance();
         if (var1.screen == null && var1.player != null) {
            if (var0.isAttack()) {
               ItemStack var2 = var1.player.getMainHandItem();
               if (ToolItems.isCopy(var2)) {
                  var0.setCanceled(true);
                  CopyTool.copy(var1.player);
               } else if (ToolItems.isObject(var2) && EditTool.groundMode) {
                  var0.setCanceled(true);
                  String var3 = EditTool.pickGroundBlock(var1.player);
                  if (var3 != null) {
                     CrowdData.Emitter var4 = null;
                     if (EditTool.pickTargetId != null) {
                        for (CrowdData.Emitter var6 : CrowdData.EMITTERS) {
                           if (var6.id.equals(EditTool.pickTargetId)) {
                              var4 = var6;
                              break;
                           }
                        }
                     }

                     if (var4 == null) {
                        var4 = EditTool.selected();
                     }

                     if (var4 != null) {
                        if (Screen.hasAltDown()) {
                           EditTool.removeGroundBlock(var4, var3);
                           Bustling.LOGGER.info("[Bustling][ground] 移除 {} -> {}", var3, var4.id);
                        } else {
                           EditTool.addGroundBlock(var4, var3);
                           Bustling.LOGGER
                              .info(
                                 "[Bustling][ground] 添加 {} -> {} 共{}项 模式={}",
                                 new Object[]{var3, var4.id, var4.groundBlocks == null ? 0 : var4.groundBlocks.size(), var4.groundMode}
                              );
                        }
                     } else {
                        Bustling.LOGGER.warn("[Bustling][ground] 拾取 {} 但没找到目标组", var3);
                     }
                  }
               } else if (ToolItems.isObject(var2) && EditTool.selectMode) {
                  var0.setCanceled(true);
                  EditTool.pickAtCrosshair(var1.player, Screen.hasAltDown());
               } else if (ToolItems.isRegion(var2)) {
                  var0.setCanceled(true);
                  WandLaser.placeFromInput(var1.player, var0);
               }
            }
         }
      }
   }
}
