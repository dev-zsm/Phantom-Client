package com.phantom.modules.impl.render;

import com.mojang.blaze3d.vertex.VertexFormat.DrawMode;
import com.phantom.event.impl.render.Render3DEvent;
import com.phantom.modules.Module;
import com.phantom.settings.ColorSetting;
import com.phantom.settings.Setting;
import com.phantom.util.render.EntityModels;
import com.phantom.util.render.Layers;
import com.phantom.util.render.RenderUtil;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

import java.awt.Color;
import java.util.List;

/**
 * CrystalEffect: flat rings around every end crystal, like the rings of Saturn. They follow the crystal as it floats,
 * spin slowly, and pass behind the crystal like real rings would.
 */
public class CrystalEffect extends Module {
    public enum ColorMode { Static, Gradient, Rainbow }

    private static final int SEGMENTS = 72;

    private final Setting<Float> range = num("Range", "Max distance to the crystals", 64.0F, 8.0F, 256.0F);
    private final Setting<Integer> rings = num("Rings", "Number of rings", 3, 1, 6);
    private final Setting<Float> radius = num("Radius", "Radius of the first ring", 1.15F, 0.5F, 4.0F);
    private final Setting<Float> ringWidth = num("RingWidth", "Width of each ring", 0.22F, 0.05F, 1.0F);
    private final Setting<Float> spacing = num("Spacing", "Gap between two rings", 0.12F, 0.0F, 1.0F);
    private final Setting<Float> tilt = num("Tilt", "Tilt of the rings (0 = flat)", 0.0F, 0.0F, 60.0F);
    private final Setting<Float> spin = num("Spin", "Spin speed (degrees per second)", 40.0F, 0.0F, 360.0F);
    private final Setting<Boolean> throughWalls = bool("ThroughWalls", "Rings visible through blocks and the crystal", false);
    private final Setting<Boolean> appear = bool("Appear", "Rings grow when a crystal spawns", true);

    private final Setting<ColorMode> colorMode = mode("ColorMode", "How the rings are colored", ColorMode.Gradient).setPage("Colors");
    private final Setting<Color> color = ((ColorSetting) color("Color", "Main ring color", new Color(140, 120, 255, 200))).synced().setPage("Colors");
    private final Setting<Color> color2 = color("Color2", "Second gradient color", new Color(255, 255, 255, 90)).setPage("Colors");
    private final Setting<Boolean> fadeOuter = bool("FadeOuter", "Outer rings are more transparent", true).setPage("Colors");
    private final Setting<Boolean> lines = bool("Lines", "Thin lines on the ring edges", true).setPage("Colors");
    private final Setting<Color> lineColor = color("LineColor", "Edge line color", new Color(255, 255, 255, 120)).setPage("Colors");

    public CrystalEffect() {
        super("CrystalEffect", "Saturn-like rings around end crystals", Category.RENDER);
        color2.setVisibility(v -> colorMode.getValue() == ColorMode.Gradient);
        lineColor.setVisibility(v -> lines.getValue());
    }

    @Override
    public void onRender3D(Render3DEvent event) {
        if (mc.world == null) return;
        float delta = event.getDelta();
        Vec3d cam = mc.gameRenderer.getCamera().getCameraPos();
        double maxSq = range.getValue() * range.getValue();
        float angle = (System.currentTimeMillis() % 3_600_000L) / 1000.0F * spin.getValue();
        Matrix4f m = event.getMatrix().peek().getPositionMatrix();
        BufferBuilder bb = null;
        for (Entity entity : mc.world.getEntities()) {
            if (!(entity instanceof EndCrystalEntity crystal) || entity.squaredDistanceTo(cam) > maxSq) continue;
            Vec3d center = center(crystal, delta);
            float grow = appear.getValue() ? Easing.OUT_CUBIC.apply(MathHelper.clamp((crystal.endCrystalAge + delta) / 12.0F, 0.0F, 1.0F)) : 1.0F;
            if (grow <= 0.0F) continue;
            if (bb == null) bb = Tessellator.getInstance().begin(DrawMode.QUADS, VertexFormats.POSITION_COLOR);
            // each crystal gets its own phase so they do not all look the same
            float phase = (crystal.getId() * 47) % 360;
            drawRings(bb, m, cam, center, grow, angle + phase);
        }
        if (bb != null) {
            var built = bb.endNullable();
            if (built != null) (throughWalls.getValue() ? Layers.quads() : Layers.quadsDepth()).draw(built);
        }
    }

    /** Middle of the floating glass cubes (the base plate left out), so the rings follow the crystal bobbing. */
    private static Vec3d center(EndCrystalEntity crystal, float delta) {
        Vec3d pos = crystal.getLerpedPos(delta);
        List<float[]> quads = EntityModels.capture(crystal, delta);
        if (quads == null || quads.isEmpty()) return pos.add(0.0, 1.2, 0.0);
        Vec3d cam = mc.gameRenderer.getCamera().getCameraPos();
        double baseTop = pos.y - cam.y + (crystal.shouldShowBottom() ? 0.55 : -1.0);
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        boolean any = false;
        for (float[] q : quads) {
            if (Math.max(Math.max(q[1], q[4]), Math.max(q[7], q[10])) < baseTop) continue; // base plate
            for (int i = 0; i < 12; i += 3) {
                minX = Math.min(minX, q[i]);
                maxX = Math.max(maxX, q[i]);
                minY = Math.min(minY, q[i + 1]);
                maxY = Math.max(maxY, q[i + 1]);
                minZ = Math.min(minZ, q[i + 2]);
                maxZ = Math.max(maxZ, q[i + 2]);
            }
            any = true;
        }
        if (!any) return pos.add(0.0, 1.2, 0.0);
        return new Vec3d((minX + maxX) * 0.5 + cam.x, (minY + maxY) * 0.5 + cam.y, (minZ + maxZ) * 0.5 + cam.z);
    }

    private void drawRings(BufferBuilder bb, Matrix4f m, Vec3d cam, Vec3d center, float grow, float spinDeg) {
        double tiltRad = Math.toRadians(tilt.getValue());
        double cosT = Math.cos(tiltRad), sinT = Math.sin(tiltRad);
        double spinRad = Math.toRadians(spinDeg);
        int count = rings.getValue();
        for (int r = 0; r < count; r++) {
            double inner = (radius.getValue() + r * (ringWidth.getValue() + spacing.getValue())) * grow;
            double outer = inner + ringWidth.getValue() * grow;
            float alpha = fadeOuter.getValue() && count > 1 ? 1.0F - 0.55F * r / (count - 1) : 1.0F;
            for (int i = 0; i < SEGMENTS; i++) {
                double a0 = Math.PI * 2.0 * i / SEGMENTS;
                double a1 = Math.PI * 2.0 * (i + 1) / SEGMENTS;
                Color c0 = ringColor(a0 + spinRad + r * 0.6, alpha);
                Color c1 = ringColor(a1 + spinRad + r * 0.6, alpha);
                vertex(bb, m, cam, point(center, inner, a0 + spinRad, cosT, sinT), c0);
                vertex(bb, m, cam, point(center, outer, a0 + spinRad, cosT, sinT), c0);
                vertex(bb, m, cam, point(center, outer, a1 + spinRad, cosT, sinT), c1);
                vertex(bb, m, cam, point(center, inner, a1 + spinRad, cosT, sinT), c1);
            }
            if (lines.getValue() && lineColor.getValue().getAlpha() > 0) {
                Color line = RenderUtil.fade(lineColor.getValue(), alpha);
                for (int i = 0; i < SEGMENTS; i += 2) {
                    double a0 = Math.PI * 2.0 * i / SEGMENTS + spinRad;
                    double a1 = Math.PI * 2.0 * (i + 2) / SEGMENTS + spinRad;
                    RenderUtil.drawLine(point(center, outer, a0, cosT, sinT), point(center, outer, a1, cosT, sinT), line, 1.0F, throughWalls.getValue());
                }
            }
        }
    }

    /** Point on a ring of radius r at angle a, the ring plane tilted around the X axis. */
    private static Vec3d point(Vec3d center, double r, double a, double cosT, double sinT) {
        double x = Math.cos(a) * r;
        double z = Math.sin(a) * r;
        return new Vec3d(center.x + x, center.y - z * sinT, center.z + z * cosT);
    }

    private Color ringColor(double angle, float alpha) {
        Color base = color.getValue();
        Color c = switch (colorMode.getValue()) {
            case Static -> base;
            case Gradient -> RenderUtil.blend(base, color2.getValue(), (float) (0.5 + 0.5 * Math.sin(angle)));
            case Rainbow -> {
                Color hue = Color.getHSBColor((float) (angle / (Math.PI * 2.0)) % 1.0F, 0.7F, 1.0F);
                yield RenderUtil.withAlpha(hue, base.getAlpha());
            }
        };
        return RenderUtil.fade(c, alpha);
    }

    private static void vertex(BufferBuilder bb, Matrix4f m, Vec3d cam, Vec3d p, Color c) {
        bb.vertex(m, (float) (p.x - cam.x), (float) (p.y - cam.y), (float) (p.z - cam.z))
                .color(c.getRed() / 255.0F, c.getGreen() / 255.0F, c.getBlue() / 255.0F, c.getAlpha() / 255.0F);
    }
}
