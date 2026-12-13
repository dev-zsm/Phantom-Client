package com.phantom.modules.impl.render;

import com.phantom.event.impl.render.Render3DEvent;
import com.phantom.modules.Module;
import com.phantom.settings.ColorSetting;
import com.phantom.settings.Setting;
import com.phantom.util.render.Layers;
import com.phantom.util.render.RenderUtil;
import com.mojang.blaze3d.vertex.VertexFormat.DrawMode;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * MaceEffect: when the mace smash particles play under someone (they just got maced), a lightning bolt shoots
 * out of them up to the sky and a round shockwave spreads on the ground from where they stand.
 */
public class MaceEffect extends Module {
    private final Setting<Boolean> onlyPlayers = bool("OnlyPlayers", "Only for players getting maced", true);
    private final Setting<Boolean> ignoreSelf = bool("IgnoreSelf", "No effect when you get maced", false);
    private final Setting<Integer> duration = num("Duration", "How long the effect lasts (ms)", 1200, 300, 4000);
    private final Setting<Boolean> sound = bool("Sound", "Plays a lightning impact sound", true);

    private final Setting<Boolean> lightning = bool("Lightning", "Lightning bolt coming out of the maced player", true).setPage("Lightning");
    private final Setting<Color> lightningColor = ((ColorSetting) color("LightningColor", "The lightning color", new Color(140, 120, 255, 255))).synced().setPage("Lightning");
    private final Setting<Float> height = num("Height", "How high the lightning goes", 25.0F, 4.0F, 80.0F).setPage("Lightning");
    private final Setting<Float> thickness = num("Thickness", "Lightning thickness", 1.0F, 0.2F, 4.0F).setPage("Lightning");
    private final Setting<Boolean> branches = bool("Branches", "Small forks on the bolt", true).setPage("Lightning");
    private final Setting<Boolean> glow = bool("Glow", "Soft glow around the bolt", true).setPage("Lightning");

    private final Setting<Boolean> shockwave = bool("Shockwave", "Round shockwave on the ground", true).setPage("Shockwave");
    private final Setting<Color> waveColor = ((ColorSetting) color("WaveColor", "The shockwave fill color", new Color(140, 120, 255, 150))).synced().setPage("Shockwave");
    private final Setting<Color> waveLine = ((ColorSetting) color("WaveLine", "The shockwave edge color", new Color(255, 255, 255, 230))).setPage("Shockwave");
    private final Setting<Float> radius = num("Radius", "How far the shockwave goes", 6.0F, 1.0F, 20.0F).setPage("Shockwave");
    private final Setting<Float> width = num("Width", "Thickness of the ring", 1.2F, 0.2F, 5.0F).setPage("Shockwave");
    private final Setting<Integer> rings = num("Rings", "Number of shockwaves", 2, 1, 5).setPage("Shockwave");
    private final Setting<Boolean> wall = bool("Wall", "Short glowing wall on the ring edge", true).setPage("Shockwave");
    private final Setting<Easing> easing = mode("Easing", "Shockwave easing", Easing.OUT_CUBIC).setPage("Shockwave");

    private static final int SEGMENTS = 64;

    private final ConcurrentLinkedQueue<Smash> smashes = new ConcurrentLinkedQueue<>();
    private final Random random = new Random();

    private static MaceEffect INSTANCE;

    public MaceEffect() {
        super("MaceEffect", "Lightning and a shockwave when someone gets maced", Category.RENDER);
        INSTANCE = this;
        lightningColor.setVisibility(v -> lightning.getValue());
        height.setVisibility(v -> lightning.getValue());
        thickness.setVisibility(v -> lightning.getValue());
        branches.setVisibility(v -> lightning.getValue());
        glow.setVisibility(v -> lightning.getValue());
        waveColor.setVisibility(v -> shockwave.getValue());
        waveLine.setVisibility(v -> shockwave.getValue());
        radius.setVisibility(v -> shockwave.getValue());
        width.setVisibility(v -> shockwave.getValue());
        rings.setVisibility(v -> shockwave.getValue());
        wall.setVisibility(v -> shockwave.getValue());
        easing.setVisibility(v -> shockwave.getValue());
    }

    @Override
    public void onDisable() {
        smashes.clear();
    }

    /**
     * Called by MixinMaceParticles each time the mace smash particles play (world event 2013, sent by the server at
     * the block under the maced entity).
     */
    public static void onSmashParticles(BlockPos pos) {
        if (INSTANCE != null && INSTANCE.isEnabled() && mc.world != null) INSTANCE.onSmash(pos);
    }

    private void onSmash(BlockPos pos) {
        Vec3d top = Vec3d.ofBottomCenter(pos.up());
        LivingEntity target = findTarget(pos, top);
        if (target != null) {
            if (onlyPlayers.getValue() && !(target instanceof PlayerEntity)) return;
            if (ignoreSelf.getValue() && target == mc.player) return;
        }
        Vec3d feet = target != null ? target.getEntityPos() : top;
        Vec3d body = feet.add(0.0, (target != null ? target.getHeight() : 1.8F) * 0.5, 0.0);
        smashes.add(new Smash(feet, body, bolt(body), System.currentTimeMillis()));
        if (sound.getValue()) {
            mc.world.playSoundClient(feet.x, feet.y, feet.z, SoundEvents.ENTITY_LIGHTNING_BOLT_IMPACT, SoundCategory.PLAYERS, 0.8F, 0.9F + random.nextFloat() * 0.2F, false);
        }
    }

    /** The living entity standing on that block (the maced one), the closest to its top if several. */
    private static LivingEntity findTarget(BlockPos pos, Vec3d top) {
        LivingEntity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (LivingEntity entity : mc.world.getEntitiesByClass(LivingEntity.class, new Box(pos.up()).expand(1.5, 2.0, 1.5), LivingEntity::isAlive)) {
            double distance = entity.getEntityPos().squaredDistanceTo(top);
            if (entity.getSteppingPos().equals(pos)) distance -= 100.0;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = entity;
            }
        }
        return best;
    }

    /** Jagged line from the body up to Height, plus a few short forks. Each list is one polyline. */
    private List<List<Vec3d>> bolt(Vec3d from) {
        List<List<Vec3d>> lines = new ArrayList<>();
        List<Vec3d> main = new ArrayList<>();
        int steps = Math.max(8, Math.round(height.getValue() / 1.6F));
        double stepY = height.getValue() / steps;
        double x = from.x, z = from.z;
        main.add(from);
        for (int i = 1; i <= steps; i++) {
            double spread = 0.25 + 0.9 * i / steps;
            x += (random.nextDouble() - 0.5) * spread;
            z += (random.nextDouble() - 0.5) * spread;
            // stay roughly above the target
            x = MathHelper.lerp(0.15, x, from.x);
            z = MathHelper.lerp(0.15, z, from.z);
            main.add(new Vec3d(x, from.y + stepY * i, z));
        }
        lines.add(main);
        if (branches.getValue()) {
            for (int i = 2; i < main.size() - 2; i++) {
                if (random.nextFloat() > 0.35F) continue;
                List<Vec3d> fork = new ArrayList<>();
                Vec3d p = main.get(i);
                double angle = random.nextDouble() * Math.PI * 2.0;
                fork.add(p);
                int len = 2 + random.nextInt(3);
                for (int j = 1; j <= len; j++) {
                    p = p.add(Math.cos(angle) * 0.7 + (random.nextDouble() - 0.5) * 0.4, stepY * (0.4 + random.nextDouble() * 0.5),
                            Math.sin(angle) * 0.7 + (random.nextDouble() - 0.5) * 0.4);
                    fork.add(p);
                }
                lines.add(fork);
            }
        }
        return lines;
    }

    @Override
    public void onRender3D(Render3DEvent event) {
        if (smashes.isEmpty()) return;
        long now = System.currentTimeMillis();
        long length = duration.getValue();
        Vec3d cam = mc.gameRenderer.getCamera().getCameraPos();
        MatrixStack matrices = event.getMatrix();
        for (Iterator<Smash> it = smashes.iterator(); it.hasNext(); ) {
            Smash smash = it.next();
            float t = (now - smash.start) / (float) length;
            if (t >= 1.0F) {
                it.remove();
                continue;
            }
            if (shockwave.getValue()) renderShockwave(matrices, cam, smash, t);
            if (lightning.getValue()) renderLightning(matrices, cam, smash, t, now);
        }
    }

    // ------------------------------------------------------------------ lightning

    private void renderLightning(MatrixStack matrices, Vec3d cam, Smash smash, float t, long now) {
        // shoots up out of the player during the first 12%, then flickers and fades
        float grow = MathHelper.clamp(t / 0.12F, 0.0F, 1.0F);
        float fade = t < 0.12F ? 1.0F : 1.0F - (t - 0.12F) / 0.88F;
        float flicker = 0.7F + 0.3F * (float) Math.abs(Math.sin((now - smash.start) * 0.045));
        float alpha = fade * flicker;
        if (alpha <= 0.01F) return;

        Color color = lightningColor.getValue();
        Color core = RenderUtil.blend(color, Color.WHITE, 0.65F);
        float w = thickness.getValue();
        Matrix4f m = matrices.peek().getPositionMatrix();
        BufferBuilder bb = Tessellator.getInstance().begin(DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        for (int l = 0; l < smash.bolt.size(); l++) {
            List<Vec3d> line = smash.bolt.get(l);
            boolean fork = l > 0;
            int visible = fork ? line.size() - 1 : (int) Math.ceil((line.size() - 1) * grow);
            if (fork && grow < 1.0F) continue;
            float scale = fork ? 0.55F : 1.0F;
            for (int i = 0; i < visible; i++) {
                Vec3d a = line.get(i);
                Vec3d b = line.get(i + 1);
                if (!fork && i == visible - 1) {
                    float part = (line.size() - 1) * grow - i;
                    b = a.lerp(b, MathHelper.clamp(part, 0.0F, 1.0F));
                }
                if (glow.getValue()) {
                    strip(bb, m, cam, a, b, 0.45F * w * scale, RenderUtil.fade(color, alpha * 0.25F));
                    strip(bb, m, cam, a, b, 0.22F * w * scale, RenderUtil.fade(color, alpha * 0.5F));
                }
                strip(bb, m, cam, a, b, 0.08F * w * scale, RenderUtil.withAlpha(core, (int) (255 * alpha)));
            }
        }
        Layers.quads().draw(bb.end());
    }

    /** A flat band from a to b, turned to face the camera. */
    private static void strip(BufferBuilder bb, Matrix4f m, Vec3d cam, Vec3d a, Vec3d b, float halfWidth, Color c) {
        Vec3d dir = b.subtract(a);
        if (dir.lengthSquared() < 1.0E-6) return;
        Vec3d side = dir.crossProduct(a.add(b).multiply(0.5).subtract(cam));
        if (side.lengthSquared() < 1.0E-8) side = dir.crossProduct(new Vec3d(1.0, 0.0, 0.0));
        side = side.normalize().multiply(halfWidth);
        vertex(bb, m, cam, a.subtract(side), c);
        vertex(bb, m, cam, a.add(side), c);
        vertex(bb, m, cam, b.add(side), c);
        vertex(bb, m, cam, b.subtract(side), c);
    }

    // ------------------------------------------------------------------ shockwave

    private void renderShockwave(MatrixStack matrices, Vec3d cam, Smash smash, float t) {
        int count = rings.getValue();
        float delay = count > 1 ? 0.35F / (count - 1) : 0.0F;
        for (int r = 0; r < count; r++) {
            float local = (t - r * delay) / (1.0F - (count - 1) * delay);
            if (local <= 0.0F || local >= 1.0F) continue;
            ring(matrices, cam, smash.feet, local, r == 0 ? 1.0F : 0.75F);
        }
    }

    private void ring(MatrixStack matrices, Vec3d cam, Vec3d center, float t, float strength) {
        float progress = easing.getValue().apply(t);
        float fade = (1.0F - t) * strength;
        double outer = radius.getValue() * progress;
        double inner = Math.max(0.0, outer - width.getValue() * (0.4 + 0.6 * (1.0F - t)));
        double y = center.y + 0.05;

        Color fill = waveColor.getValue();
        Color fillOuter = RenderUtil.fade(fill, fade);
        Color fillInner = RenderUtil.withAlpha(fill, 0);
        Color edge = RenderUtil.fade(waveLine.getValue(), fade);

        Matrix4f m = matrices.peek().getPositionMatrix();
        BufferBuilder bb = Tessellator.getInstance().begin(DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        double wallHeight = 0.6 * (1.0F - t) + 0.1;
        Color wallTop = RenderUtil.withAlpha(fill, 0);
        for (int i = 0; i < SEGMENTS; i++) {
            double a0 = Math.PI * 2.0 * i / SEGMENTS;
            double a1 = Math.PI * 2.0 * (i + 1) / SEGMENTS;
            double c0 = Math.cos(a0), s0 = Math.sin(a0), c1 = Math.cos(a1), s1 = Math.sin(a1);
            // ground band: transparent inside, colored on the edge
            vertex(bb, m, cam, center.x + c0 * inner, y, center.z + s0 * inner, fillInner);
            vertex(bb, m, cam, center.x + c0 * outer, y, center.z + s0 * outer, fillOuter);
            vertex(bb, m, cam, center.x + c1 * outer, y, center.z + s1 * outer, fillOuter);
            vertex(bb, m, cam, center.x + c1 * inner, y, center.z + s1 * inner, fillInner);
            if (wall.getValue()) {
                vertex(bb, m, cam, center.x + c0 * outer, y, center.z + s0 * outer, fillOuter);
                vertex(bb, m, cam, center.x + c0 * outer, y + wallHeight, center.z + s0 * outer, wallTop);
                vertex(bb, m, cam, center.x + c1 * outer, y + wallHeight, center.z + s1 * outer, wallTop);
                vertex(bb, m, cam, center.x + c1 * outer, y, center.z + s1 * outer, fillOuter);
            }
        }
        Layers.quads().draw(bb.end());

        if (edge.getAlpha() > 0) {
            for (int i = 0; i < SEGMENTS; i++) {
                double a0 = Math.PI * 2.0 * i / SEGMENTS;
                double a1 = Math.PI * 2.0 * (i + 1) / SEGMENTS;
                RenderUtil.drawLine(new Vec3d(center.x + Math.cos(a0) * outer, y, center.z + Math.sin(a0) * outer),
                        new Vec3d(center.x + Math.cos(a1) * outer, y, center.z + Math.sin(a1) * outer), edge, 2.0F);
            }
        }
    }

    private static void vertex(BufferBuilder bb, Matrix4f m, Vec3d cam, Vec3d p, Color c) {
        vertex(bb, m, cam, p.x, p.y, p.z, c);
    }

    private static void vertex(BufferBuilder bb, Matrix4f m, Vec3d cam, double x, double y, double z, Color c) {
        bb.vertex(m, (float) (x - cam.x), (float) (y - cam.y), (float) (z - cam.z))
                .color(c.getRed() / 255.0F, c.getGreen() / 255.0F, c.getBlue() / 255.0F, c.getAlpha() / 255.0F);
    }

    private record Smash(Vec3d feet, Vec3d body, List<List<Vec3d>> bolt, long start) {
    }
}
