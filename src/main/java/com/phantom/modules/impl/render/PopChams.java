package com.phantom.modules.impl.render;

import com.phantom.event.impl.network.PacketEvent;
import com.phantom.event.impl.render.Render3DEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.modules.Module;
import com.phantom.settings.Setting;
import com.phantom.util.render.EntityModels;
import com.phantom.util.render.Ghosts;
import com.phantom.util.render.RenderUtil;
import net.minecraft.client.network.OtherClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** PopChams (Hachimi): a ghost of the player where they popped a totem, animated then faded out. */
public class PopChams extends Module {
    private static final byte TOTEM_POP = 35;

    private final Setting<Boolean> onlyOne = bool("OnlyOne", "Only allow one ghost per player.", false);
    private final Setting<Boolean> fadeOut = bool("FadeOut", "Fades out the color.", true);
    private final Setting<Boolean> ignoreSelf = bool("IgnoreSelf", "Ignore your self pops.", true);
    private final Setting<ShapeMode> shape = mode("Shape", "How the shapes are rendered.", ShapeMode.Both);
    private final Setting<Color> side = color("Side", "The side color.", new Color(255, 255, 255, 25));
    private final Setting<Color> line = color("Line", "The line color.", new Color(255, 255, 255, 127));
    private final Setting<Float> scale = num("Scale", "Model scale.", 1.0F, 0.0F, 3.0F);
    private final Setting<Float> scaleTo = num("ScaleTo", "Scale animation", 1.0F, 0.0F, 3.0F);
    private final Setting<Float> yadd = num("Yadd", "Position animation", 0.0F, -5.0F, 5.0F);
    private final Setting<Float> spin = num("Spin", "Add yaw", 0.0F, 0.0F, 720.0F);
    private final Setting<Easing> easing = mode("Easing", "Animation easing", Easing.LINEAR);
    private final Setting<Integer> animationTime = num("AnimationTime", "Animation length.", 1000, 0, 2000);
    private final Setting<Boolean> noSwing = bool("NoSwing", "Ghost will never swing.", false);
    private final Setting<Boolean> sneaking = bool("Sneaking", "Ghost will press shift.", false);
    private final Setting<Boolean> shine = bool("Shine", "Enables model shine", false);

    private final List<Ghost> ghosts = new ArrayList<>();

    public PopChams() {
        super("PopChams", "Renders a ghost where players pop totem.", Category.RENDER);
    }

    @Override
    public void onDisable() {
        synchronized (ghosts) {
            ghosts.clear();
        }
    }

    @Subscribe
    private void onPacket(PacketEvent.Receive event) {
        if (mc.world == null || !(event.getPacket() instanceof EntityStatusS2CPacket packet) || packet.getStatus() != TOTEM_POP) return;
        mc.execute(() -> {
            if (mc.world == null) return;
            Entity entity = packet.getEntity(mc.world);
            if (!(entity instanceof PlayerEntity player)) return;
            if (ignoreSelf.getValue() && player == mc.player) return;
            synchronized (ghosts) {
                if (onlyOne.getValue()) ghosts.removeIf(g -> g.uuid.equals(player.getUuid()));
                ghosts.add(new Ghost(player));
            }
        });
    }

    @Override
    public void onRender3D(Render3DEvent event) {
        if (mc.world == null || shape.getValue() == ShapeMode.None) return;
        long now = System.currentTimeMillis();
        long length = Math.max(1, animationTime.getValue());
        Vec3d cam = mc.gameRenderer.getCamera().getCameraPos();
        synchronized (ghosts) {
            ghosts.removeIf(g -> now - g.start >= length);
            for (Ghost ghost : ghosts) {
                float progress = easing.getValue().apply((now - ghost.start) / (float) length);
                List<float[]> quads = EntityModels.capture(ghost.entity, 1.0F);
                if (quads == null) continue;
                List<float[]> posed = transform(quads, ghost.entity.getEntityPos().subtract(cam), progress);
                float fade = fadeOut.getValue() ? 1.0F - progress : 1.0F;
                ShapeMode mode = shape.getValue();
                if (mode.sides()) EntityModels.drawFill(event.getMatrix(), posed, RenderUtil.fade(side.getValue(), fade), true);
                if (shine.getValue()) ModelShine.draw(event.getMatrix(), posed, RenderUtil.fade(side.getValue(), fade), now % 100_000L / 1000.0F);
                if (mode.lines()) EntityModels.drawLines(posed, RenderUtil.fade(line.getValue(), fade), 1.5F, true);
            }
        }
    }

    /** Scale (Scale -> ScaleTo), lift (Yadd) and turn (Spin) the captured model around its feet. */
    private List<float[]> transform(List<float[]> quads, Vec3d origin, float progress) {
        float s = MathHelper.lerp(progress, scale.getValue(), scaleTo.getValue());
        float lift = yadd.getValue() * progress;
        double angle = Math.toRadians(spin.getValue() * progress);
        float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
        float ox = (float) origin.x, oy = (float) origin.y, oz = (float) origin.z;
        List<float[]> out = new ArrayList<>(quads.size());
        for (float[] q : quads) {
            float[] n = new float[12];
            for (int i = 0; i < 12; i += 3) {
                float x = q[i] - ox, y = q[i + 1] - oy, z = q[i + 2] - oz;
                float rx = x * cos - z * sin, rz = x * sin + z * cos;
                n[i] = ox + rx * s;
                n[i + 1] = oy + y * s + lift;
                n[i + 2] = oz + rz * s;
            }
            out.add(n);
        }
        return out;
    }

    /** A frozen copy of the player as they were when the totem popped. */
    private final class Ghost {
        final UUID uuid;
        final OtherClientPlayerEntity entity;
        final long start = System.currentTimeMillis();

        Ghost(PlayerEntity player) {
            this.uuid = player.getUuid();
            this.entity = Ghosts.copy(player);
            if (!noSwing.getValue()) {
                entity.handSwinging = player.handSwinging;
                entity.handSwingTicks = player.handSwingTicks;
                entity.handSwingProgress = player.handSwingProgress;
                entity.lastHandSwingProgress = player.lastHandSwingProgress;
                entity.preferredHand = player.preferredHand;
            }
            if (sneaking.getValue()) {
                entity.setSneaking(true);
                entity.setPose(EntityPose.CROUCHING);
            }
            // same leg pose: same limb speed and swing phase as the player at the pop
            float limbSpeed = player.limbAnimator.getSpeed();
            float limbProgress = player.limbAnimator.getAnimationProgress();
            entity.limbAnimator.setSpeed(limbSpeed);
            entity.limbAnimator.updateLimbs(limbSpeed, 1.0F, limbSpeed > 0.0001F ? limbProgress / limbSpeed : 0.0F);
        }
    }
}
