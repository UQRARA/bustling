package dev.bustling;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Marked devices (diffusers and sound field devices) share the vanilla spawner block with spawning disabled. */
public final class DeviceBlocks {
    private DeviceBlocks() {}

    public static InteractionResult place(Item item, UseOnContext context) {
        ItemStack hand = context.getItemInHand();
        boolean isDiffuser = ToolItems.isDevice(hand);
        boolean isSound = ToolItems.isSoundDevice(hand);
        if (!(context.getLevel() instanceof ServerLevel level) || (!isDiffuser && !isSound)) {
            return item.useOn(context);
        }
        if (!ServerCrowdStore.writable()) return InteractionResult.FAIL;
        BlockPos pos = new BlockPlaceContext(context).getClickedPos();
        InteractionResult result = item.useOn(context);
        if (result.consumesAction() && level.getBlockEntity(pos) instanceof SpawnerBlockEntity spawner) {
            disableSpawner(level, pos, spawner);
            String dim = level.dimension().location().toString();
            var plot = SablePlots.plotAt(level, pos.getX() + .5, pos.getZ() + .5);
            if (isSound) {
                String mount = SoundDeviceData.mountFromClickedFace(context.getClickedFace());
                ServerCrowdStore.placeSoundDevice(dim, pos.getX(), pos.getY(), pos.getZ(), plot, mount);
            } else {
                ServerCrowdStore.placeDiffuser(dim, pos.getX(), pos.getY(), pos.getZ(), plot);
            }
        }
        return result;
    }

    static void prepareSpawner(ServerLevel level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof SpawnerBlockEntity spawner) disableSpawner(level, pos, spawner);
    }

    public static void disableSpawner(ServerLevel level, BlockPos pos, SpawnerBlockEntity spawner) {
        CompoundTag options = new CompoundTag();
        options.putShort("MinSpawnDelay", (short) 200);
        options.putShort("MaxSpawnDelay", (short) 800);
        options.putShort("SpawnCount", (short) 0);
        options.putShort("MaxNearbyEntities", (short) 0);
        options.putShort("RequiredPlayerRange", (short) 0);
        options.put("SpawnPotentials", new ListTag());
        spawner.getSpawner().load(level, pos, options);
        spawner.setChanged();
        BlockState state = level.getBlockState(pos);
        level.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
    }

    public static void replaced(ServerLevel level, BlockPos pos) {
        if (!ServerCrowdStore.hasDevice(level, pos)) return;
        var server = level.getServer();
        BlockPos target = pos.immutable();
        server.tell(new TickTask(server.getTickCount(), () -> {
            if (level.hasChunkAt(target) && !level.getBlockState(target).is(Blocks.SPAWNER)) {
                ServerCrowdStore.removeDeviceAt(level, target);
            }
        }));
    }

    static void drop(Level world, Player player, BlockPos pos, BlockState state) {
        if (!(world instanceof ServerLevel level) || !state.is(Blocks.SPAWNER)) return;
        CrowdData.Emitter device = ServerCrowdStore.deviceAt(level, pos);
        if (device == null) return;
        if (player != null && !player.isCreative()) {
            ItemStack dropStack = SoundDeviceData.isSoundDevice(device)
                    ? ToolItems.Kind.SOUND_DEVICE.stack()
                    : ToolItems.Kind.DEVICE.stack();
            level.addFreshEntity(new ItemEntity(level, pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5, dropStack));
        }
    }

    public static boolean isDevice(ServerLevel level, BlockPos pos) {
        return ServerCrowdStore.hasDevice(level, pos);
    }

    static String key(ServerLevel level, BlockPos pos) {
        return DiffuserData.key(level.dimension().location().toString(), pos.getX(), pos.getY(), pos.getZ());
    }

    static String soundKey(ServerLevel level, BlockPos pos) {
        return SoundDeviceData.key(level.dimension().location().toString(), pos.getX(), pos.getY(), pos.getZ());
    }
}
