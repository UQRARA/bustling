package dev.bustling;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.fabricmc.loader.api.FabricLoader;

/** Rebuilds display-only TaCZ stacks from compact model and attachment IDs. */
final class TaczEquipment {
    private static final String API = "com.tacz.guns.api.item.";
    private static final String[] SLOTS = {"SCOPE", "MUZZLE", "STOCK", "GRIP", "LASER", "EXTENDED_MAG"};
    private static boolean checked;
    private static Bindings api;

    private TaczEquipment() {}

    private static Bindings bindings() {
        if (checked) return api;
        checked = true;
        if (!FabricLoader.getInstance().isModLoaded("tacz")) return null;
        try {
            api = Bindings.load();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            Bustling.LOGGER.warn("Optional TaCZ equipment API unavailable", failure);
        }
        return api;
    }

    static CrowdLoadouts.Gun capture(ItemStack stack, HolderLookup.Provider registry) {
        var bridge = bindings();
        if (bridge == null || !bridge.gun.isInstance(stack.getItem())) return null;
        var gun = stack.getItem();
        try {
            String id = id(bridge.gunId.invoke(gun, stack));
            if (id == null) return null;
            String display = id(bridge.displayId.invoke(gun, stack));
            if ("tacz:default".equals(display)) display = null;
            Map<String, CrowdLoadouts.Attachment> attachments = new LinkedHashMap<>();
            for (var slot : bridge.slots.entrySet()) {
                String part = id(bridge.attachmentId.invoke(gun, stack, slot.getValue()));
                if (part == null) continue;
                var installed = (ItemStack)bridge.attachment.invoke(gun, registry, stack, slot.getValue());
                String skin = bridge.attachmentType.isInstance(installed.getItem())
                        ? id(bridge.attachmentSkin.invoke(installed.getItem(), installed)) : null;
                if ("tacz:default".equals(skin)) skin = null;
                attachments.put(slot.getKey(), new CrowdLoadouts.Attachment(part, skin));
            }
            return new CrowdLoadouts.Gun(id, display, attachments.isEmpty() ? null : Map.copyOf(attachments));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            unavailable(failure);
            return null;
        }
    }

    static ItemStack rebuild(ItemStack base, CrowdLoadouts.Gun style, HolderLookup.Provider registry) {
        var bridge = bindings();
        if (bridge == null || base == null || !bridge.gun.isInstance(base.getItem())) return null;
        var stack = base.copy();
        var gun = stack.getItem();
        try {
            bridge.setGunId.invoke(gun, stack, new ResourceLocation(style.id()));
            if (style.display() != null) bridge.setDisplayId.invoke(gun, stack, new ResourceLocation(style.display()));
            if (style.attachments() != null) for (var part : style.attachments().entrySet()) {
                if (!bridge.slots.containsKey(part.getKey())) continue;
                var builder = bridge.builder.invoke(null);
                bridge.builderId.invoke(builder, new ResourceLocation(part.getValue().id()));
                if (part.getValue().skin() != null) {
                    bridge.builderSkin.invoke(builder, new ResourceLocation(part.getValue().skin()));
                }
                var attachment = (ItemStack)bridge.build.invoke(builder);
                bridge.install.invoke(gun, registry, stack, attachment);
            }
            return stack;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            unavailable(failure);
            return null;
        }
    }

    private static String id(Object value) {
        if (!(value instanceof ResourceLocation key) || key.getNamespace().equals("tacz") && key.getPath().equals("empty")) return null;
        String id = key.toString();
        return CrowdLoadouts.validItemId(id) ? id : null;
    }

    private static void unavailable(Throwable failure) {
        api = null;
        Bustling.LOGGER.warn("Disabled optional TaCZ equipment data after an API error", failure);
    }

    private record Bindings(Class<?> gun, Class<?> attachmentType, Method gunId, Method displayId,
                            Method setGunId, Method setDisplayId, Method attachmentId, Method attachment,
                            Method attachmentSkin, Method install, Method builder, Method builderId,
                            Method builderSkin, Method build, Map<String, Object> slots) {
        static Bindings load() throws ReflectiveOperationException {
            var gun = Class.forName(API + "IGun");
            var parts = Class.forName(API + "IAttachment");
            var slotType = Class.forName(API + "attachment.AttachmentType");
            var builder = Class.forName(API + "builder.AttachmentItemBuilder");
            var slots = new LinkedHashMap<String, Object>();
            for (String name : SLOTS) slots.put(name, slotType.getField(name).get(null));
            return new Bindings(gun, parts, gun.getMethod("getGunId", ItemStack.class),
                    gun.getMethod("getGunDisplayId", ItemStack.class),
                    gun.getMethod("setGunId", ItemStack.class, ResourceLocation.class),
                    gun.getMethod("setGunDisplayId", ItemStack.class, ResourceLocation.class),
                    gun.getMethod("getAttachmentId", ItemStack.class, slotType),
                    gun.getMethod("getAttachment", HolderLookup.Provider.class, ItemStack.class, slotType),
                    parts.getMethod("getSkinId", ItemStack.class),
                    gun.getMethod("installAttachment", HolderLookup.Provider.class, ItemStack.class, ItemStack.class),
                    builder.getMethod("create"), builder.getMethod("setId", ResourceLocation.class),
                    builder.getMethod("setSkinId", ResourceLocation.class), builder.getMethod("build"), slots);
        }
    }
}
