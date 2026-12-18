package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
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

    /** Returns true when this walker carries a TaCZ firearm in MAINHAND. */
    static boolean hasTaczGun(CrowdData.Emitter row, int member) {
        if (row == null || WorldSystem.isCompatDisabled("tacz")) return false;
        var choice = TaczProfile.choice(row, member);
        if (choice == null || choice.empty()) return false;
        if (choice.gun() != null || choice.item().startsWith("tacz:")) return true;
        return TaczEquipment.isGunItem(item(choice));
    }

    /** Returns true when this walker carries any ranged weapon (TaCZ gun or vanilla bow/crossbow/trident). */
    static boolean hasRangedWeapon(CrowdData.Emitter row, int member) {
        if (hasTaczGun(row, member)) return true;
        var choice = TaczProfile.choice(row, member);
        if (choice == null || choice.empty()) return false;
        String id = choice.item();
        return "minecraft:bow".equals(id) || "minecraft:crossbow".equals(id) || "minecraft:trident".equals(id);
    }

    /** Simulation and audio must not depend on a viewer's cosmetic equipment toggle. */
    static ItemStack mainHandStack(CrowdData.Emitter row, int member) {
        if (row == null) return ItemStack.EMPTY;
        var choice = TaczProfile.choice(row, member);
        if (choice == null || choice.empty()) return ItemStack.EMPTY;
        var stack = item(choice);
        return stack == null ? ItemStack.EMPTY : stack;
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
            if (GUNS.size() > 256) GUNS.pollFirstEntry();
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
                                 int member, ItemStack[] previous, boolean umbrella) {
        boolean changed = false;
        for (var slot : SLOTS) {
            if (umbrella && slot == CrowdLoadouts.Slot.OFFHAND) continue;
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

    /** Freeze the six resolved choices, including explicit empty slots, before the actor retires. */
    static ItemStack[] snapshot(CrowdData.Emitter row, int index) {
        var group = CrowdRoster.equipment(row, index);
        if (row.equipment == null && group == null) return null;
        ItemStack[] slots = new ItemStack[SLOTS.length];
        for (var slot : SLOTS) {
            var choices = CrowdLoadouts.row(group, slot);
            if (choices.isEmpty()) choices = CrowdLoadouts.row(row.equipment, slot);
            var choice = CrowdLoadouts.pick(choices, row.id, index, slot);
            if (choice == null) continue;
            var stack = item(choice);
            if (stack != null && (stack.isEmpty() || fits(slot, naturalSlot(stack.getItem()))))
                slots[slot.ordinal()] = stack.copy();
        }
        return slots;
    }

    static void corpse(LivingEntity living, ItemStack[] slots, Runnable render) {
        if (living == null || slots == null && WorldSystem.showEquipment) {
            render.run();
            return;
        }
        var previous = takeScratch();
        try {
            if (!WorldSystem.showEquipment) conceal(living,previous);
            else for (int i = 0; i < slots.length; i++) {
                if (slots[i] == null) continue;
                previous[i] = living.getItemBySlot(ENTITY_SLOTS[i]);
                living.setItemSlot(ENTITY_SLOTS[i],slots[i]);
            }
            render.run();
        } finally { restore(living,previous); }
    }

    @SuppressWarnings("unchecked")
    static void fallen(PlayerModel<?> model, PoseStack pose, MultiBufferSource buffers, int light, ItemStack[] slots) {
        var minecraft = Minecraft.getInstance();
        if (minecraft.level == null || !WorldSystem.showEquipment || slots == null) return;
        if (equipmentProxy == null || equipmentProxy.level() != minecraft.level)
            equipmentProxy = new ArmorStand(EntityType.ARMOR_STAND, minecraft.level);
        if (playerLayers == null) playerLayers = new PlayerLayers(minecraft);
        playerLayers.model = (PlayerModel<LivingEntity>)model;
        corpse(equipmentProxy,slots,() -> playerLayers.draw(equipmentProxy,pose,buffers,light,true));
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
        var mount = row == null ? null : CrowdRoster.mount(row, ghost.idx());
        Entity mountEntity = mount == null ? null : CrowdMounts.entity(row, ghost.idx(), mount);
        if (mountEntity != null) {
            pose.pushPose();
            try {
                CrowdMounts.animateAndRender(dispatcher, mountEntity, partial, pose, buffers, light, row, ghost);
                var offset = CrowdMounts.riderOffset(mountEntity, entity, mount, ghost);
                pose.translate(offset.x, offset.y, offset.z);
                renderMobRider(dispatcher, entity, mountEntity, x, y, z, yaw, partial, pose, buffers, light, row, ghost);
            } finally {
                pose.popPose();
            }
            return;
        }
        renderMobRider(dispatcher, entity, null, x, y, z, yaw, partial, pose, buffers, light, row, ghost);
    }

    private static void renderMobRider(EntityRenderDispatcher dispatcher, Entity entity, Entity mountEntity,
                                       double x, double y, double z, float yaw, float partial,
                                       PoseStack pose, MultiBufferSource buffers, int light,
                                       CrowdData.Emitter row, CrowdSampler.Ghost ghost) {
        boolean show = WorldSystem.showEquipment;
        var group = show ? CrowdRoster.equipment(row, ghost.idx()) : null;
        if (!(entity instanceof LivingEntity living)) {
            YsmClientModels.animate(entity, row, ghost);
            float scale = CrowdSizes.scaleFactor(row, ghost.idx());
            pose.pushPose();
            try {
                if (Math.abs(scale - 1f) > 1e-4f) pose.scale(scale, scale, scale);
                RenderPolicy.render(dispatcher, entity, x, y, z, yaw, partial, pose, buffers, light);
            } finally {
                pose.popPose();
            }
            return;
        }
        var previous = show && row.equipment == null && group == null ? null : takeScratch();
        boolean keepEquipped = show && YsmClientModels.isCrowdPlayer(living);
        try {
            if (previous != null) {
                if (show) equip(living, row, group, ghost.idx(), previous, false);
                else conceal(living, previous);
            }
            // YSM evaluates held-item poses and slot conditions on its own living model.
            YsmClientModels.animate(entity, row, ghost);
            CrowdMounts.withMountedVehicle(living, mountEntity, () ->
                    renderWithHeadPose(dispatcher, living, x, y, z, yaw, partial, pose, buffers, light, row, ghost));
        } finally {
            if (previous != null) {
                if (keepEquipped) {
                    Arrays.fill(previous, null);
                    SCRATCH.addFirst(previous);
                } else {
                    restore(living, previous);
                }
            }
        }
    }

    static void renderWithHeadPose(EntityRenderDispatcher dispatcher, LivingEntity living, double x, double y, double z,
                                   float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light,
                                   CrowdData.Emitter row, CrowdSampler.Ghost ghost) {
        float prevHead = living.yHeadRot, prevHeadO = living.yHeadRotO;
        float prevXRot = living.getXRot(), prevXRotO = living.xRotO;
        var head = CrowdPlayerAnimation.headPose(row, ghost);
        float headYaw = (float)Math.toDegrees(head.yaw());
        float headPitch = (float)Math.toDegrees(head.pitch());
        living.yHeadRot = living.yHeadRotO = headYaw;
        living.setXRot(headPitch);
        living.xRotO = headPitch;
        var transition = row == null ? null : CrowdNavigation.motionPose(row, ghost.idx());
        boolean mounted = row != null && CrowdRoster.mount(row, ghost.idx()) != null;
        float seat = mounted ? 0 : (transition == null ? (ghost.move() == CrowdSeat.SITTING ? 1 : 0) : transition.seat);
        float sleep = mounted ? 0 : (transition == null ? (ghost.move() == CrowdSeat.SLEEPING ? 1 : 0) : transition.sleep);
        float sizeScale = CrowdSizes.scaleFactor(row, ghost.idx());
        pose.pushPose();
        try {
            if (Math.abs(sizeScale - 1f) > 1e-4f) pose.scale(sizeScale, sizeScale, sizeScale);
            if (seat > .01f && YsmClientModels.isCrowdPlayer(living)) {
                pose.translate(0, -.64 * seat, 0);
            }
            if (sleep > .01f) {
                pose.translate(0, .20 * sleep, 0);
                pose.mulPose(Axis.XP.rotation((float)(-Math.PI / 2 * sleep)));
            }
            CrowdUmbrellas.beginProxy(living, row, ghost);
            try {
                RenderPolicy.render(dispatcher, living, x, y, z, yaw, partial, pose, buffers, light);
            } finally { CrowdUmbrellas.finishProxy(); }
        } finally {
            pose.popPose();
            living.yHeadRot = prevHead;
            living.yHeadRotO = prevHeadO;
            living.setXRot(prevXRot);
            living.xRotO = prevXRotO;
        }
    }

    /** Temporarily applies a deterministic single-person Profile onto any LivingEntity for live 3D card previews. */
    static void withSingleProfile(LivingEntity entity, CrowdLoadouts.Profile profile, Runnable render) {
        if (entity == null) {
            render.run();
            return;
        }
        var previous = takeScratch();
        try {
            for (var slot : SLOTS) {
                int idx = slot.ordinal();
                var choice = CrowdLoadouts.singleChoice(profile, slot);
                ItemStack stack = choice == null ? ItemStack.EMPTY : item(choice);
                if (stack == null || (!stack.isEmpty() && !fits(slot, naturalSlot(stack.getItem())))) {
                    stack = ItemStack.EMPTY;
                }
                var original = entity.getItemBySlot(ENTITY_SLOTS[idx]);
                previous[idx] = original;
                entity.setItemSlot(ENTITY_SLOTS[idx], stack);
            }
            render.run();
        } finally {
            restore(entity, previous);
        }
    }

    /** Renders single-person armor, elytra, custom heads, weapons & TaCZ guns directly onto a preview PlayerModel. */
    @SuppressWarnings("unchecked")
    static void previewPlayerEquipment(PlayerModel<?> model, PoseStack pose, MultiBufferSource buffers, int light,
                                       CrowdLoadouts.Profile profile) {
        if (model == null || profile == null || !CrowdLoadouts.hasAnyItem(profile)) return;
        var minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return;
        if (equipmentProxy == null || equipmentProxy.level() != minecraft.level) {
            equipmentProxy = new ArmorStand(EntityType.ARMOR_STAND, minecraft.level);
        }
        var proxy = equipmentProxy;
        if (playerLayers == null) playerLayers = new PlayerLayers(minecraft);
        playerLayers.model = (PlayerModel<LivingEntity>) model;
        withSingleProfile(proxy, profile, () -> playerLayers.draw(proxy, pose, buffers, light, false));
    }

    @SuppressWarnings("unchecked")
    static void player(PlayerModel<?> model, PoseStack pose, MultiBufferSource buffers, int light,
                       CrowdData.Emitter row, CrowdSampler.Ghost ghost, boolean umbrella) {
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
            if (!equip(proxy, row, group, ghost.idx(), previous, umbrella)) return;
            if (playerLayers == null) playerLayers = new PlayerLayers(minecraft);
            playerLayers.model = (PlayerModel<LivingEntity>)model;
            playerLayers.draw(proxy, pose, buffers, light, false);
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
            return ResourceLocation.withDefaultNamespace("textures/entity/player/wide/steve.png");
        }

        void draw(ArmorStand proxy, PoseStack pose, MultiBufferSource buffers, int light, boolean fallen) {
            hands.render(pose, buffers, light, proxy, 0, 0, 0, 0, 0, 0);
            armor.render(pose, buffers, light, proxy, 0, 0, 0, 0, 0, 0);
            if (fallen) pose.pushPose();
            try {
                if (fallen) model.body.translateAndRotate(pose);
                wings.render(pose, buffers, light, proxy, 0, 0, 0, 0, 0, 0);
            } finally { if (fallen) pose.popPose(); }
            head.render(pose, buffers, light, proxy, 0, 0, 0, 0, 0, 0);
        }
    }
}
