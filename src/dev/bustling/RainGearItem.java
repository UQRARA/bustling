package dev.bustling;

import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** Each rain item supplies the identity used by the model loader and the behavior menu. */
enum RainGearItem {
    STANDARD_UMBRELLA("standard_umbrella");

    final ResourceLocation id;
    RainGearItem(String path) { id = ResourceLocation.fromNamespaceAndPath("bustling", path); }
    String nameText() { return Component.translatable(id.toLanguageKey("item")).getString(); }
    ModelResourceLocation modelPart(String part) {
        return ModelResourceLocation.standalone(id.withPath("item/" + id.getPath() + "_" + part));
    }
}
