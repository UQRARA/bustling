package dev.bustling;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

/** Tool identity travels in vanilla item components, so no registry entry is needed. */
public final class ToolItems {
    private static final String MARK = "bustling:tool";

    public enum Kind implements StringRepresentable {
        REGION("region_editor", "Region Editor"),
        POINT("point_tool", "Point Tool"),
        OBJECT("object_editor", "Object Editor"),
        COPY("copy_tool", "Copy Tool"),
        SETTINGS("client_settings", "Client Settings"),
        DEVICE("diffusion_device", "Diffusion Device"),
        DISTRICT("district_tool", "District Tool"),
        SOUND_DEVICE("sound_device", "Sound Field Device");

        public final String id;
        private final String label;

        Kind(String id, String label) {
            this.id = id;
            this.label = label;
        }

        @Override public String getSerializedName() { return id; }

        Item carrier() {
            return switch (this) {
                case REGION -> Items.POPPED_CHORUS_FRUIT;
                case POINT -> Items.NAUTILUS_SHELL;
                case OBJECT -> Items.PHANTOM_MEMBRANE;
                case COPY -> Items.SHULKER_SHELL;
                case SETTINGS -> Items.HEART_OF_THE_SEA;
                case DEVICE -> Items.SPAWNER;
                case DISTRICT -> Items.HEART_OF_THE_SEA;
                case SOUND_DEVICE -> Items.SPAWNER;
            };
        }

        public ItemStack stack() {
            ItemStack stack = new ItemStack(carrier());
            CompoundTag marker = new CompoundTag();
            marker.putString(MARK, id);
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(marker));
            boolean blockCarrier = this == DEVICE || this == SOUND_DEVICE;
            String prefix = blockCarrier ? "block" : "item";
            stack.set(DataComponents.ITEM_NAME, Component.translatableWithFallback(prefix + ".bustling." + id, label));
            if (!blockCarrier) stack.set(DataComponents.MAX_STACK_SIZE, 1);
            return stack;
        }
    }

    private ToolItems() {}

    public static Kind kind(ItemStack stack) {
        if (stack.isEmpty()) return null;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || !data.contains(MARK)) return null;
        String id = data.getUnsafe().getString(MARK);
        for (Kind kind : Kind.values()) {
            if (kind.id.equals(id)) return stack.is(kind.carrier()) ? kind : null;
        }
        return null;
    }

    public static boolean isRegion(ItemStack stack) { return kind(stack) == Kind.REGION; }
    public static boolean isObject(ItemStack stack) { return kind(stack) == Kind.OBJECT; }
    public static boolean isCopy(ItemStack stack) { return kind(stack) == Kind.COPY; }
    public static boolean isSettings(ItemStack stack) { return kind(stack) == Kind.SETTINGS; }
    public static boolean isDevice(ItemStack stack) { return kind(stack) == Kind.DEVICE; }
    public static boolean isSoundDevice(ItemStack stack) { return kind(stack) == Kind.SOUND_DEVICE; }
    public static boolean isDistrict(ItemStack stack) { return kind(stack) == Kind.DISTRICT; }

    public static boolean isDrawingTool(ItemStack stack) {
        return switch (kind(stack)) {
            case REGION, OBJECT -> true;
            case null, default -> false;
        };
    }
}
