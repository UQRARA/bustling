package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.VillagerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import org.joml.Quaternionf;

/** Render-only weather behaviour shared by locally simulated walkers and network snapshots. */
public final class CrowdUmbrellas {
    private static final Map<String, Map<Integer, State>> layouts = new HashMap<>();
    private static ClientLevel world;
    private static LivingEntity proxy;
    private static State proxyState;
    private static ModelPart raisedPart;
    private static float restX, restY, restZ;
    private static InteractionHand hiddenHand;
    private static ItemStack hiddenItem;

    static final class State {
        boolean simplified;
        final UmbrellaStyle.Motion motion = new UmbrellaStyle.Motion();
        long seen, nextCheck;
        boolean exposed;
        float blend, canopy;
        int rgb;
    }

    static void clear() {
        layouts.clear();
        world = null;
        endProxy();
    }

    static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var level = Minecraft.getInstance().level;
        if (world != level) { clear(); world = level; }
        if (level == null || layouts.isEmpty()) return;
        long tick = level.getGameTime();
        if (tick % 100 == 0) layouts.values().removeIf(actors -> {
            actors.values().removeIf(state -> tick - state.seen > 80);
            return actors.isEmpty();
        });
    }

    static State sample(CrowdData.Emitter row, CrowdSampler.Ghost ghost) {
        var mc = Minecraft.getInstance();
        var level = mc.level;
        if (level == null || row == null || CrowdRoster.formationMember(row, ghost.idx())) return null;
        if (level != world) { clear(); world = level; }
        var actors = layouts.get(row.id);
        if (!level.isRaining() && actors == null) return null;
        long seed = UmbrellaStyle.seed(row.id, ghost.idx());
        boolean allowed = level.isRaining() && UmbrellaStyle.selected(seed)
                && ghost.move() != CrowdSeat.SLEEPING && !CrowdWater.floating(ghost.move());
        State state = actors == null ? null : actors.get(ghost.idx());
        if (!allowed && state == null) return null;
        long tick = level.getGameTime();
        if (state == null) {
            if (actors == null) {
                actors = new HashMap<>();
                layouts.put(row.id, actors);
            }
            state = new State();
            actors.put(ghost.idx(), state);
        }
        if (allowed && tick >= state.nextCheck) {
            var head = new Vec3(ghost.x(), ghost.y() + Math.max(.25, ghost.size() * .82), ghost.z());
            var sample = BlockPos.containing(head);
            var frame = row.subLevel == null ? null : SablePlots.frame(level, row, true);
            var rainPos = frame == null ? sample : BlockPos.containing(frame.toWorld(head));
            state.exposed = level.hasChunkAt(rainPos) && level.isRainingAt(rainPos)
                    && (frame == null || level.canSeeSky(sample));
            state.nextCheck = tick + 6 + (seed >>> 48) % 5;
        }
        double time = tick + mc.getFrameTime();
        state.simplified = CrowdRenderRange.distant(ghost.x(),ghost.y(),ghost.z());
        state.seen = tick;
        state.motion.target(allowed && state.exposed, time, UmbrellaStyle.delay(seed));
        float progress = state.motion.blend(time);
        state.blend = UmbrellaStyle.arm(progress);
        state.canopy = UmbrellaStyle.canopy(progress);
        if (allowed) state.rgb = UmbrellaStyle.color(seed).rgb;
        if (!allowed && state.blend <= 0) {
            actors.remove(ghost.idx());
            if (actors.isEmpty()) layouts.remove(row.id);
        }
        return state.blend > .001f ? state : null;
    }

    static void raise(ModelPart arm, float amount) {
        arm.xRot += (-1.22f - arm.xRot) * amount;
        arm.yRot *= 1 - amount;
        arm.zRot += (-.12f - arm.zRot) * amount;
    }

    static void draw(HumanoidModel<?> model, PoseStack pose, MultiBufferSource buffers, int light, State state) {
        var arm = model.leftArm;
        pose.pushPose();
        try {
            model.translateToHand(HumanoidArm.LEFT, pose);
            pose.translate(.055f, .57f, 0);
            pose.mulPose(new Quaternionf().rotationZYX(arm.zRot, arm.yRot, arm.xRot).conjugate());
            UmbrellaMesh.draw(pose, buffers, light, state, -.34f, .47f);
        } finally { pose.popPose(); }
    }

    static void beginProxy(LivingEntity entity, CrowdData.Emitter row, CrowdSampler.Ghost ghost) {
        proxyState = sample(row, ghost);
        proxy = entity;
    }

    static void endProxy() { proxy = null; proxyState = null; }

    /** Called after this proxy's native pose, before the renderer acquires its body vertex buffer. */
    public static void posed(LivingEntity entity, EntityModel<?> model, PoseStack pose, MultiBufferSource buffers, int light) {
        if (entity != proxy || proxyState == null) return;
        if (model instanceof HumanoidModel<?> humanoid) {
            remember(humanoid.leftArm);
            var hand = entity.getMainArm() == HumanoidArm.RIGHT ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
            var held = entity.getItemInHand(hand);
            if (!held.isEmpty()) {
                hiddenHand = hand;
                hiddenItem = held;
                entity.setItemInHand(hand, ItemStack.EMPTY);
            }
            raise(humanoid.leftArm, proxyState.blend);
            if (humanoid instanceof PlayerModel<?> player) player.leftSleeve.copyFrom(player.leftArm);
            draw(humanoid, pose, buffers, light, proxyState);
        } else if (model instanceof VillagerModel<?> villager) {
            var arms = villager.root().getChild("arms");
            remember(arms);
            // The vanilla villager's hands share one folded-arms bone.
            arms.xRot = arms.getInitialPose().xRot - .46f * proxyState.blend;
            pose.pushPose();
            try {
                arms.translateAndRotate(pose);
                pose.translate(.12f, .22f, -.11f);
                pose.mulPose(com.mojang.math.Axis.XP.rotation(-arms.xRot));
                UmbrellaMesh.draw(pose, buffers, light, proxyState, -.09f, .12f);
            } finally { pose.popPose(); }

        }
    }

    private static void remember(ModelPart part) {
        raisedPart = part;
        restX = part.xRot;
        restY = part.yRot;
        restZ = part.zRot;
    }

    static void finishProxy() {
        if (raisedPart != null) {
            raisedPart.xRot = restX;
            raisedPart.yRot = restY;
            raisedPart.zRot = restZ;
            raisedPart = null;
        }
        if (hiddenItem != null) {
            proxy.setItemInHand(hiddenHand, hiddenItem);
            hiddenItem = null;
            hiddenHand = null;
        }
        endProxy();
    }
}
