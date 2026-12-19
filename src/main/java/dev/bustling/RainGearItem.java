package dev.bustling;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** Each rain item supplies the identity used by the mesh loader and the behavior menu. */
enum RainGearItem {
    STANDARD_UMBRELLA("standard_umbrella");

    final ResourceLocation id;
    RainGearItem(String path) { id = new ResourceLocation("bustling", path); }
    String nameText() { return Component.translatable(id.toLanguageKey("item")).getString(); }
    ResourceLocation objPart(String part) {
        return new ResourceLocation(id.getNamespace(), "models/item/" + id.getPath() + "_" + part + ".obj");
    }
}
