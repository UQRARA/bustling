package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.CustomHeadLayer;
import net.minecraft.client.renderer.entity.layers.ElytraLayer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

final class CrowdEquipmentRender {
    private static final CrowdLoadouts.Slot[] SLOTS = CrowdLoadouts.Slot.values();
    private static final EquipmentSlot[] ENTITY_SLOTS = {
            EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND, EquipmentSlot.HEAD,
            EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };
    private static final Map<String, ItemStack> ITEMS = new HashMap<>();
    private static final LinkedHashMap<GunKey, ItemStack> GUNS = new LinkedHashMap<>(64, .75f, true);
    private record GunKey(String item, CrowdLoadouts.Gun gun) {}
    private static final ArrayDeque<ItemStack[]> SCRATCH = new ArrayDeque<>();
    private static PlayerLayers playerLayers;
    private static ArmorStand equipmentProxy;

    private CrowdEquipmentRender() {}

    static void clear() {
        equipmentProxy = null;
        GUNS.clear();
        playerLayers = null;
    }

    static ItemStack item(String id) {
        if (CrowdLoadouts.EMPTY.equals(id)) return ItemStack.EMPTY;
        var cached = ITEMS.get(id);
        if (cached != null) return cached;
        var key = ResourceLocation.tryParse(id);
        if (key == null) return null;
        var item = BuiltInRegistries.ITEM.getOptional(key).orElse(null);
        if (item == null) return null;
        var stack = item.getDefaultInstance();
        ITEMS.put(id, stack);
        return stack;
    }

    static ItemStack item(CrowdLoadouts.Choice choice) {
        var base = item(choice.item());
        if (choice.gun() == null || base == null) return base;
        var level = Minecraft.getInstance().level;
        if (level == null) return null;
        var key = new GunKey(choice.item(), choice.gun());
        var stack = GUNS.get(key);
        if (stack != null) return stack;
        stack = TaczEquipment.rebuild(base, choice.gun(), level.registryAccess());
        if (stack != null) {
            GUNS.put(key, stack);
            if (GUNS.size() > 256) GUNS.remove(GUNS.keySet().iterator().next());
        }
        return stack;
    }

    static EquipmentSlot naturalSlot(Item item) {
        if (item instanceof Equipable equipable) return equipable.getEquipmentSlot();
        if (item instanceof BlockItem block && block.getBlock() instanceof Equipable equipable) {
            return equipable.getEquipmentSlot();
        }
        return null;
    }

    static boolean fits(CrowdLoadouts.Slot slot, EquipmentSlot natural) {
        return slot.ordinal() < 2 || natural == ENTITY_SLOTS[slot.ordinal()];
    }

    private static ItemStack[] takeScratch() {
        var array = SCRATCH.pollFirst();
        return array == null ? new ItemStack[SLOTS.length] : array;
    }

    private static boolean equip(LivingEntity entity, CrowdData.Emitter row, CrowdLoadouts.Profile group,
                                 int member, ItemStack[] previous) {
        boolean changed = false;
        for (var slot : SLOTS) {
            var choices = CrowdLoadouts.row(group, slot);
            if (choices.isEmpty()) choices = CrowdLoadouts.row(row.equipment, slot);
            var choice = CrowdLoadouts.pick(choices, row.id, member, slot);
            if (choice == null) continue;
            var stack = item(choice);
            if (stack == null || !stack.isEmpty() && !fits(slot, naturalSlot(stack.getItem()))) continue;
            int index = slot.ordinal();
            var original = entity.getItemBySlot(ENTITY_SLOTS[index]);
            if (original == stack) continue;
            previous[index] = original;
            entity.setItemSlot(ENTITY_SLOTS[index], stack);
            changed = true;
        }
        return changed;
    }

    private static void conceal(LivingEntity entity, ItemStack[] previous) {
        for (int i = 0; i < ENTITY_SLOTS.length; i++) {
            var original = entity.getItemBySlot(ENTITY_SLOTS[i]);
            if (original.isEmpty()) continue;
            previous[i] = original;
            entity.setItemSlot(ENTITY_SLOTS[i], ItemStack.EMPTY);
        }
    }

    private static void restore(LivingEntity entity, ItemStack[] previous) {
        try {
            for (int i = 0; i < previous.length; i++) {
                if (previous[i] != null) entity.setItemSlot(ENTITY_SLOTS[i], previous[i]);
            }
        } finally {
            Arrays.fill(previous, null);
            SCRATCH.addFirst(previous);
        }
    }

    /** Modify only the existing visual proxy for the duration of its native renderer. */
    static void mob(EntityRenderDispatcher dispatcher, Entity entity, double x, double y, double z, float yaw,
                    float partial, PoseStack pose, MultiBufferSource buffers, int light,
                    CrowdData.Emitter row, CrowdSampler.Ghost ghost) {
        boolean show = WorldSystem.showEquipment;
        var group = show ? CrowdRoster.equipment(row, ghost.idx()) : null;
        if (!(entity instanceof LivingEntity living) || show && row.equipment == null && group == null) {
            YsmClientModels.animate(entity, row, ghost);
            RenderPolicy.render(dispatcher, entity, x, y, z, yaw, partial, pose, buffers, light);
            return;
        }
        var previous = takeScratch();
        try {
            if (show) equip(living, row, group, ghost.idx(), previous);
            else conceal(living, previous);
            // YSM evaluates held-item poses and slot conditions on its own living model.
            YsmClientModels.animate(entity, row, ghost);
            RenderPolicy.render(dispatcher, entity, x, y, z, yaw, partial, pose, buffers, light);
        } finally { restore(living, previous); }
    }

    @SuppressWarnings("unchecked")
    static void player(PlayerModel<?> model, PoseStack pose, MultiBufferSource buffers, int light,
                       CrowdData.Emitter row, CrowdSampler.Ghost ghost) {
        if (!WorldSystem.showEquipment) return;
        var group = CrowdRoster.equipment(row, ghost.idx());
        if (row.equipment == null && group == null) return;
        var minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return;
        if (equipmentProxy == null || equipmentProxy.level() != minecraft.level) {
            equipmentProxy = new ArmorStand(EntityType.ARMOR_STAND, minecraft.level);
        }
        var proxy = equipmentProxy;
        var previous = takeScratch();
        try {
            if (!equip(proxy, row, group, ghost.idx(), previous)) return;
            if (playerLayers == null) playerLayers = new PlayerLayers(minecraft);
            playerLayers.model = (PlayerModel<LivingEntity>)model;
            playerLayers.draw(proxy, pose, buffers, light);
        } finally { restore(proxy, previous); }
    }

    private static final class PlayerLayers implements RenderLayerParent<LivingEntity, PlayerModel<LivingEntity>> {
        private final ItemInHandLayer<LivingEntity, PlayerModel<LivingEntity>> hands;
        private final HumanoidArmorLayer<LivingEntity, PlayerModel<LivingEntity>, HumanoidModel<LivingEntity>> armor;
        private final ElytraLayer<LivingEntity, PlayerModel<LivingEntity>> wings;
        private final CustomHeadLayer<LivingEntity, PlayerModel<LivingEntity>> head;
        private PlayerModel<LivingEntity> model;

        PlayerLayers(Minecraft minecraft) {
            var models = minecraft.getEntityModels();
            var items = minecraft.getEntityRenderDispatcher().getItemInHandRenderer();
            hands = new ItemInHandLayer<>(this, items);
            armor = new HumanoidArmorLayer<>(this, new HumanoidModel<>(models.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                    new HumanoidModel<>(models.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)), minecraft.getModelManager());
            wings = new ElytraLayer<>(this, models);
            head = new CustomHeadLayer<>(this, models, items);
        }

        @Override public PlayerModel<LivingEntity> getModel() { return model; }
        @Override public ResourceLocation getTextureLocation(LivingEntity entity) {
            return new ResourceLocation("textures/entity/player/wide/steve.png");
        }

        void draw(ArmorStand proxy, PoseStack pose, MultiBufferSource buffers, int light) {
            hands.render(pose, buffers, light, proxy, 0, 0, 0, 0, 0, 0);
            armor.render(pose, buffers, light, proxy, 0, 0, 0, 0, 0, 0);
            wings.render(pose, buffers, light, proxy, 0, 0, 0, 0, 0, 0);
            head.render(pose, buffers, light, proxy, 0, 0, 0, 0, 0, 0);
        }
    }
}
