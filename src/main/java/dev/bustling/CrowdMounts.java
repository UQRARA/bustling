package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Saddleable;
import net.minecraft.world.entity.animal.horse.AbstractChestedHorse;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.entity.animal.horse.Llama;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.BoatItem;
import net.minecraft.world.item.DyeableLeatherItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MinecartItem;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.phys.Vec3;

/** Client proxy management, presets, inventory extraction, and mounted rendering helpers. */
final class CrowdMounts {
    record Preset(String key, CrowdTeams.Mount mount, Item icon) {}

    private static final String GROUP_PREFIX = "__mount__:";
    private static final double PLAYER_VEHICLE_ATTACHMENT_Y = 0.35;
    private static final Field VEHICLE_FIELD = findVehicleField();

    static final List<Preset> PRESETS = List.of(
            new Preset("mount.preset.horse", new CrowdTeams.Mount("minecraft:horse"), Items.HORSE_SPAWN_EGG),
            new Preset("mount.preset.donkey", new CrowdTeams.Mount("minecraft:donkey"), Items.DONKEY_SPAWN_EGG),
            new Preset("mount.preset.mule", new CrowdTeams.Mount("minecraft:mule"), Items.MULE_SPAWN_EGG),
            new Preset("mount.preset.camel", new CrowdTeams.Mount("minecraft:camel"), Items.CAMEL_SPAWN_EGG),
            new Preset("mount.preset.skeleton_horse", new CrowdTeams.Mount("minecraft:skeleton_horse"), Items.SKELETON_HORSE_SPAWN_EGG),
            new Preset("mount.preset.zombie_horse", new CrowdTeams.Mount("minecraft:zombie_horse"), Items.ZOMBIE_HORSE_SPAWN_EGG),
            new Preset("mount.preset.llama", new CrowdTeams.Mount("minecraft:llama"), Items.LLAMA_SPAWN_EGG),
            new Preset("mount.preset.pig", new CrowdTeams.Mount("minecraft:pig"), Items.PIG_SPAWN_EGG),
            new Preset("mount.preset.strider", new CrowdTeams.Mount("minecraft:strider"), Items.STRIDER_SPAWN_EGG),
            new Preset("mount.preset.boat", new CrowdTeams.Mount("minecraft:boat", "{Type:\"oak\"}", null), Items.OAK_BOAT),
            new Preset("mount.preset.minecart", new CrowdTeams.Mount("minecraft:minecart"), Items.MINECART),
            new Preset("mount.preset.ravager", new CrowdTeams.Mount("minecraft:ravager"), Items.RAVAGER_SPAWN_EGG)
    );

    private CrowdMounts() {}

    private static Field findVehicleField() {
        for (String name : new String[]{"f_19824_", "vehicle"}) {
            try {
                Field field = Entity.class.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    static CrowdTeams.Mount fromStack(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        Item item = stack.getItem();
        if (item instanceof SpawnEggItem egg) {
            CompoundTag tag = stack.getTag();
            EntityType<?> type = egg.getType(tag);
            String id = MobLibrary.idOf(type);
            if (!CrowdLoadouts.validItemId(id)) return null;
            CompoundTag entityTag = tag != null && tag.contains("EntityTag", Tag.TAG_COMPOUND)
                    ? tag.getCompound("EntityTag") : null;
            String nbt = entityTag == null || entityTag.isEmpty() ? null : entityTag.toString();
            String custom = stack.hasCustomHoverName() ? stack.getHoverName().getString() : null;
            return new CrowdTeams.Mount(id, nbt, custom);
        }
        if (item instanceof BoatItem) {
            ResourceLocation key = BuiltInRegistries.ITEM.getKey(item);
            String path = key.getPath();
            boolean chest = path.contains("_chest_");
            String boatType = null;
            for (Boat.Type type : Boat.Type.values()) {
                if (path.startsWith(type.getSerializedName() + "_")) {
                    boatType = type.getSerializedName();
                    break;
                }
            }
            String id = chest ? "minecraft:chest_boat" : "minecraft:boat";
            String nbt = boatType == null ? null : "{Type:\"" + boatType + "\"}";
            String custom = stack.hasCustomHoverName() ? stack.getHoverName().getString() : null;
            return new CrowdTeams.Mount(id, nbt, custom);
        }
        if (item instanceof MinecartItem) {
            String id = BuiltInRegistries.ITEM.getKey(item).toString();
            if (MobLibrary.byId(id) == null) id = "minecraft:minecart";
            String custom = stack.hasCustomHoverName() ? stack.getHoverName().getString() : null;
            return new CrowdTeams.Mount(id, null, custom);
        }
        return null;
    }

    static boolean canChoose(ItemStack stack) {
        return fromStack(stack) != null;
    }

    static String displayName(CrowdTeams.Mount mount) {
        if (mount == null) return Texts.tr("mount.none");
        if (mount.name() != null && !mount.name().isBlank()) return mount.name();
        if (YsmClientModels.isModelRow(mount.id())) {
            var listing = ClientSkinPacks.listing(mount.id());
            if (listing != null) return listing.name();
        }
        String name = MobLibrary.displayNameOf(mount.id());
        return name == null || name.isBlank() ? mount.id() : name;
    }

    static ItemStack icon(CrowdTeams.Mount mount) {
        if (mount == null) return ItemStack.EMPTY;
        for (Preset preset : PRESETS) {
            if (preset.mount().id().equals(mount.id())) return new ItemStack(preset.icon());
        }
        EntityType<?> type = MobLibrary.byId(mount.id());
        if (type != null) {
            SpawnEggItem egg = SpawnEggItem.byId(type);
            if (egg != null) return new ItemStack(egg);
        }
        if ("minecraft:chest_boat".equals(mount.id())) return new ItemStack(Items.OAK_CHEST_BOAT);
        if ("minecraft:boat".equals(mount.id())) return new ItemStack(Items.OAK_BOAT);
        if (mount.id().endsWith("minecart")) {
            ResourceLocation rl = ResourceLocation.tryParse(mount.id());
            if (rl != null && BuiltInRegistries.ITEM.containsKey(rl)) {
                return new ItemStack(BuiltInRegistries.ITEM.get(rl));
            }
            return new ItemStack(Items.MINECART);
        }
        return new ItemStack(Items.SADDLE);
    }

    static Entity entity(CrowdData.Emitter row, int index, CrowdTeams.Mount mount) {
        if (mount == null || mount.id() == null || !mount.valid()) return null;
        String group = GROUP_PREFIX + (row == null ? "preview" : row.id);
        boolean blankNbt = mount.nbt() == null || mount.nbt().isBlank();
        String effectiveNbt = blankNbt ? "" : mount.nbt();
        if (blankNbt && Boolean.FALSE.equals(mount.saddle())
                && ("minecraft:pig".equals(mount.id()) || "minecraft:strider".equals(mount.id()))) {
            effectiveNbt = "{Saddle:0b}";
        }
        Entity proxy = YsmClientModels.instance(group, index, mount.id(), effectiveNbt);
        if (proxy == null) return null;
        proxy.setCustomName(null);
        proxy.setCustomNameVisible(false);
        applyGear(proxy, mount, blankNbt);
        return proxy;
    }

    private static void applyGear(Entity proxy, CrowdTeams.Mount mount, boolean blankNbt) {
        boolean wantSaddle = mount.saddle() != null ? mount.saddle() : blankNbt;
        if (proxy instanceof AbstractHorse horse) {
            try {
                if (horse.isSaddled() != wantSaddle) {
                    horse.getSlot(0).set(wantSaddle ? new ItemStack(Items.SADDLE) : ItemStack.EMPTY);
                }
            } catch (Throwable ignored) {}
        } else if (wantSaddle && proxy instanceof Saddleable saddleable) {
            try {
                if (!saddleable.isSaddled() && saddleable.isSaddleable()) {
                    saddleable.equipSaddle(null);
                }
            } catch (Throwable ignored) {}
        }
        if (proxy instanceof AbstractHorse horse) {
            try {
                ItemStack target = armorStack(mount);
                boolean accept = !target.isEmpty() && horse.isArmor(target);
                if (accept) {
                    ItemStack cur = horse instanceof Horse h ? h.getArmor() : horse.getSlot(1).get();
                    if (!ItemStack.matches(cur, target)) horse.getSlot(1).set(target);
                } else if (blankNbt || mount.armor() != null) {
                    ItemStack cur = horse instanceof Horse h ? h.getArmor() : horse.getSlot(1).get();
                    if (!cur.isEmpty()) horse.getSlot(1).set(ItemStack.EMPTY);
                }
            } catch (Throwable ignored) {}
        }
        if (proxy instanceof AbstractChestedHorse chested) {
            try {
                boolean wantChest = Boolean.TRUE.equals(mount.chest());
                if ((blankNbt || mount.chest() != null) && chested.hasChest() != wantChest) {
                    chested.setChest(wantChest);
                }
            } catch (Throwable ignored) {}
        }
    }

    static ItemStack armorStack(CrowdTeams.Mount mount) {
        if (mount == null || mount.armor() == null) return ItemStack.EMPTY;
        ItemStack cached = CrowdEquipmentRender.item(mount.armor());
        if (cached == null || cached.isEmpty()) return ItemStack.EMPTY;
        ItemStack copy = cached.copy();
        if (mount.armorColor() != null && copy.getItem() instanceof DyeableLeatherItem dyeable) {
            dyeable.setColor(copy, mount.armorColor());
        }
        return copy;
    }

    static Integer armorColor(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        if (stack.getItem() instanceof DyeableLeatherItem dyeable && dyeable.hasCustomColor(stack)) {
            return dyeable.getColor(stack) & 0xffffff;
        }
        return null;
    }

    static boolean supportsSaddle(Entity preview) {
        return preview instanceof Saddleable;
    }

    static boolean supportsArmor(Entity preview) {
        if (!(preview instanceof AbstractHorse horse)) return false;
        return horse.isArmor(new ItemStack(Items.IRON_HORSE_ARMOR))
                || horse.isArmor(new ItemStack(Items.RED_CARPET));
    }

    static boolean acceptsArmor(Entity preview, ItemStack stack) {
        return preview instanceof AbstractHorse horse && stack != null && !stack.isEmpty() && horse.isArmor(stack);
    }

    static boolean supportsChest(Entity preview, CrowdTeams.Mount mount) {
        return preview instanceof AbstractChestedHorse
                || (mount != null && ("minecraft:boat".equals(mount.id()) || "minecraft:chest_boat".equals(mount.id())));
    }

    static boolean hasSaddle(CrowdTeams.Mount mount, Entity preview) {
        if (mount == null || !supportsSaddle(preview)) return false;
        if (mount.saddle() != null) return mount.saddle();
        return mount.nbt() == null || mount.nbt().isBlank() || ((Saddleable)preview).isSaddled();
    }

    static boolean hasChest(CrowdTeams.Mount mount, Entity preview) {
        if (mount == null || !supportsChest(preview, mount)) return false;
        if ("minecraft:chest_boat".equals(mount.id())) return true;
        return Boolean.TRUE.equals(mount.chest());
    }

    static List<ItemStack> quickArmorChoices(Entity preview) {
        if (!(preview instanceof AbstractHorse horse)) return List.of();
        List<ItemStack> out = new ArrayList<>();
        Item[] candidates = {
                Items.LEATHER_HORSE_ARMOR, Items.IRON_HORSE_ARMOR, Items.GOLDEN_HORSE_ARMOR, Items.DIAMOND_HORSE_ARMOR,
                Items.WHITE_CARPET, Items.RED_CARPET, Items.ORANGE_CARPET, Items.YELLOW_CARPET,
                Items.LIME_CARPET, Items.CYAN_CARPET, Items.BLUE_CARPET, Items.PURPLE_CARPET, Items.BLACK_CARPET
        };
        for (Item item : candidates) {
            ItemStack stack = new ItemStack(item);
            if (horse.isArmor(stack)) out.add(stack);
        }
        return List.copyOf(out);
    }

    static CrowdTeams.Mount sanitizeGear(CrowdTeams.Mount mount, Entity preview) {
        if (mount == null || preview == null) return mount;
        Boolean saddle = supportsSaddle(preview) ? mount.saddle() : null;
        ItemStack armor = armorStack(mount);
        String armorId = acceptsArmor(preview, armor) ? mount.armor() : null;
        Integer color = armorId == null ? null : mount.armorColor();
        Boolean chest = supportsChest(preview, mount) && !"minecraft:boat".equals(mount.id()) && !"minecraft:chest_boat".equals(mount.id())
                ? mount.chest() : null;
        return new CrowdTeams.Mount(mount.id(), mount.nbt(), mount.name(), mount.offset(), saddle, armorId, color, chest);
    }

    static Vec3 playerMountOffset(CrowdData.Emitter row, CrowdSampler.Ghost ghost, CrowdTeams.Mount mount) {
        Entity mountEntity = entity(row, ghost.idx(), mount);
        return mountEntity == null ? null : riderOffset(mountEntity, null, mount, ghost);
    }

    static void renderPlayerMount(PoseStack pose, MultiBufferSource buffers, int light,
                                  CrowdData.Emitter row, CrowdSampler.Ghost ghost, CrowdTeams.Mount mount) {
        Entity mountEntity = entity(row, ghost.idx(), mount);
        if (mountEntity == null) return;
        var mc = Minecraft.getInstance();
        float scale = ghost.size() / 2f;
        float invScale = scale > 1e-4f ? 1f / scale : 1f;
        pose.pushPose();
        try {
            // Undo PlayerModel's flip/scale/pivot so the mount stands right on the ghost's ground origin.
            pose.translate(0, 1.501, 0);
            pose.scale(-invScale, -invScale, invScale);
            pose.mulPose(Axis.YP.rotation((float)Math.PI));
            animateAndRender(mc.getEntityRenderDispatcher(), mountEntity, 0, pose, buffers, light, row, ghost);
        } finally {
            pose.popPose();
        }
    }

    static void animateAndRender(EntityRenderDispatcher dispatcher, Entity mountEntity, float partial,
                                 PoseStack pose, MultiBufferSource buffers, int light,
                                 CrowdData.Emitter row, CrowdSampler.Ghost ghost) {
        animateMount(mountEntity, row, ghost);
        float yaw = mountEntity instanceof LivingEntity living ? living.yHeadRot : 0;
        float pitch = mountEntity instanceof LivingEntity living ? living.getXRot() : 0;
        try {
            if (mountEntity instanceof LivingEntity living) {
                var transition = row == null ? null : CrowdNavigation.motionPose(row, ghost.idx());
                float turn = transition == null ? 0 : transition.turn;
                float walk = ForgeJdk.clamp(ghost.move(), 0, 1);
                living.yHeadRot = living.yHeadRotO = turn * 14f;
                living.setXRot((float)Math.sin(ghost.gait()) * 3.5f * walk);
                living.xRotO = living.getXRot();
            }
            RenderPolicy.render(dispatcher, mountEntity, 0, 0, 0, 0, partial, pose, buffers, light);
        } finally {
            if (mountEntity instanceof LivingEntity living) {
                living.yHeadRot = living.yHeadRotO = yaw;
                living.setXRot(pitch);
                living.xRotO = pitch;
            }
        }
    }

    static void animateMount(Entity mountEntity, CrowdData.Emitter row, CrowdSampler.Ghost ghost) {
        float rawMove = ghost.move();
        boolean inWater = CrowdWater.floating(rawMove);
        float swim = CrowdWater.swimBlend(rawMove);
        float visualMove = inWater ? swim : Math.max(0f, rawMove);
        var effectiveGhost = visualMove == rawMove ? ghost : new CrowdSampler.Ghost(
                ghost.x(), ghost.y(), ghost.z(), ghost.yaw(), ghost.alpha(),
                ghost.size(), ghost.color(), ghost.idx(), ghost.gait(), visualMove);
        boolean grounded = !inWater && (row == null || CrowdNavigation.grounded(row, ghost.idx()));
        if (mountEntity.onGround() != grounded) mountEntity.setOnGround(grounded);
        if (mountEntity.isSwimming() != (swim > .1f)) mountEntity.setSwimming(swim > .1f);
        boolean sprinting = !inWater && CrowdPace.runBlend(rawMove) > .25f;
        if (mountEntity.isSprinting() != sprinting) mountEntity.setSprinting(sprinting);
        MobMotion.animate(mountEntity, row, effectiveGhost);
    }

    static Vec3 riderOffset(Entity mount, Entity riderProxy, CrowdTeams.Mount spec, CrowdSampler.Ghost ghost) {
        if (mount == null) return Vec3.ZERO;
        double prevX = mount.getX(), prevY = mount.getY(), prevZ = mount.getZ();
        float prevYRot = mount.getYRot(), prevYRotO = mount.yRotO;
        mount.setPos(0, 0, 0);
        mount.setYRot(0);
        mount.yRotO = 0;
        double seatY;
        try {
            seatY = mount.getPassengersRidingOffset();
        } catch (Throwable ignored) {
            seatY = mount.getBbHeight() * 0.72;
        } finally {
            mount.setPos(prevX, prevY, prevZ);
            mount.setYRot(prevYRot);
            mount.yRotO = prevYRotO;
        }
        double attachY = PLAYER_VEHICLE_ATTACHMENT_Y;
        if (riderProxy != null) {
            try {
                attachY = -riderProxy.getMyRidingOffset();
            } catch (Throwable ignored) {
                attachY = riderProxy instanceof Player ? PLAYER_VEHICLE_ATTACHMENT_Y : 0.0;
            }
        }
        double walk = ForgeJdk.clamp(ghost.move(), 0, 1);
        double bounce = 0.025 * walk * Math.abs(Math.sin(ghost.gait()));
        double manual = spec != null && spec.offset() != null ? spec.offset() : 0.0;
        return new Vec3(0.0, seatY - attachY + bounce + manual, 0.0);
    }

    static void withMountedVehicle(LivingEntity rider, Entity mount, Runnable render) {
        if (rider == null || mount == null || YsmClientModels.isCrowdPlayer(rider) || VEHICLE_FIELD == null) {
            render.run();
            return;
        }
        Object previous = null;
        boolean changed = false;
        try {
            previous = VEHICLE_FIELD.get(rider);
            VEHICLE_FIELD.set(rider, mount);
            changed = true;
        } catch (Throwable ignored) {}
        try {
            render.run();
        } finally {
            if (changed) {
                try { VEHICLE_FIELD.set(rider, previous); } catch (Throwable ignored) {}
            }
        }
    }
}
