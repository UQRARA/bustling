package dev.bustling;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

final class PresetButton extends Button {
   private final PerformancePreset preset;

   PresetButton(int var1, int var2, int var3, PerformancePreset var4, Runnable var5) {
      super(var1, var2, var3, var3, Component.literal(Texts.tr("world.preset_" + var4.key())), var1x -> var5.run(), DEFAULT_NARRATION);
      this.preset = var4;
      this.setTooltip(Tooltip.create(this.getMessage()));
   }

   protected void renderWidget(GuiGraphics var1, int var2, int var3, float var4) {
      PanelSkin.preset(var1, this, this.preset);
   }
}
