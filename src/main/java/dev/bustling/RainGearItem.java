package dev.bustling;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

enum RainGearItem {
   STANDARD_UMBRELLA("standard_umbrella");

   final ResourceLocation id;

   private RainGearItem(String var3) {
      this.id = Compat1201.rl("bustling", var3);
   }

   String nameText() {
      return Component.translatable(this.id.toLanguageKey("item")).getString();
   }

   ResourceLocation modelPart(String var1) {
      return this.id.withPath("item/" + this.id.getPath() + "_" + var1);
   }
}
