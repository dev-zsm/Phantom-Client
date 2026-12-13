package com.phantom.util.render;

import com.mojang.blaze3d.vertex.VertexFormat.DrawMode;
import com.phantom.mixin.render.EndCrystalEntityRendererAccessor;
import com.phantom.mixin.render.LivingEntityRendererInvoker;
import com.phantom.util.traits.Util;
import net.minecraft.client.model.Model;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.render.entity.EndCrystalEntityRenderer;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.state.EndCrystalEntityRenderState;
import net.minecraft.client.render.entity.state.EntityRenderState;
import net.minecraft.client.render.entity.state.LivingEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/**
 * Captures the geometry of an entity's model (posed as vanilla would draw it this frame) and draws it as a flat
 * colored fill and/or a wireframe. Chams, Shader fills and LogoutSpots models are made of this.
 */
public final class EntityModels implements Util {
    private EntityModels() {
    }

    /** Camera-relative quads (12 floats each) of the entity's model, or null if it has no model we can draw. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static List<float[]> capture(Entity entity, float tickDelta) {
        EntityRenderer renderer = mc.getEntityRenderDispatcher().getRenderer(entity);
        if (renderer == null) return null;
        try {
            Vec3d cam = mc.gameRenderer.getCamera().getCameraPos();
            Vec3d pos = entity.getLerpedPos(tickDelta);
            MatrixStack matrices = new MatrixStack();
            matrices.translate(pos.x - cam.x, pos.y - cam.y, pos.z - cam.z);
            QuadCollector collector = new QuadCollector();

            if (renderer instanceof LivingEntityRenderer living) {
                LivingEntityRenderState state = (LivingEntityRenderState) renderer.getAndUpdateRenderState(entity, tickDelta);
                applyOffset(matrices, renderer, state);
                float scale = state.baseScale;
                matrices.scale(scale, scale, scale);
                ((LivingEntityRendererInvoker) living).phantom$setupTransforms(state, matrices, state.bodyYaw, scale);
                matrices.scale(-1.0F, -1.0F, 1.0F);
                ((LivingEntityRendererInvoker) living).phantom$scale(state, matrices);
                matrices.translate(0.0F, -1.501F, 0.0F);
                Model model = living.getModel();
                model.setAngles(state);
                model.render(matrices, collector, 15728880, OverlayTexture.DEFAULT_UV, -1);
            } else if (renderer instanceof EndCrystalEntityRenderer crystal) {
                EndCrystalEntityRenderState state = (EndCrystalEntityRenderState) renderer.getAndUpdateRenderState(entity, tickDelta);
                applyOffset(matrices, renderer, state);
                matrices.scale(2.0F, 2.0F, 2.0F);
                matrices.translate(0.0F, -0.5F, 0.0F);
                Model model = ((EndCrystalEntityRendererAccessor) crystal).phantom$getModel();
                model.setAngles(state);
                model.render(matrices, collector, 15728880, OverlayTexture.DEFAULT_UV, -1);
            } else {
                return null;
            }
            return collector.quads;
        } catch (Throwable ignored) {
            return null; // an unusual renderer: callers fall back to a box
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void applyOffset(MatrixStack matrices, EntityRenderer renderer, EntityRenderState state) {
        Vec3d offset = renderer.getPositionOffset(state);
        matrices.translate(offset.x, offset.y, offset.z);
    }

    /** Flat colored fill of the captured quads. */
    public static void drawFill(MatrixStack stack, List<float[]> quads, Color color, boolean throughWalls) {
        if (quads == null || quads.isEmpty() || color.getAlpha() == 0) return;
        Matrix4f matrix = stack.peek().getPositionMatrix();
        float r = color.getRed() / 255.0F, g = color.getGreen() / 255.0F, b = color.getBlue() / 255.0F, a = color.getAlpha() / 255.0F;
        BufferBuilder buffer = Tessellator.getInstance().begin(DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        for (float[] q : quads) {
            for (int i = 0; i < 12; i += 3) buffer.vertex(matrix, q[i], q[i + 1], q[i + 2]).color(r, g, b, a);
        }
        (throughWalls ? Layers.quads() : Layers.quadsDepth()).draw(buffer.end());
    }

    /** Wireframe of the captured quads (every face edge). */
    public static void drawLines(List<float[]> quads, Color color, float lineWidth, boolean throughWalls) {
        if (quads == null || quads.isEmpty() || color.getAlpha() == 0) return;
        Vec3d cam = mc.gameRenderer.getCamera().getCameraPos();
        for (float[] q : quads) {
            for (int i = 0; i < 4; i++) {
                int a = i * 3, b = ((i + 1) % 4) * 3;
                RenderUtil.drawLine(
                    new Vec3d(q[a] + cam.x, q[a + 1] + cam.y, q[a + 2] + cam.z),
                    new Vec3d(q[b] + cam.x, q[b + 1] + cam.y, q[b + 2] + cam.z),
                    color, lineWidth, throughWalls);
            }
        }
    }

    /** Model fill + wireframe, or a box when the entity has no capturable model. */
    public static void draw(MatrixStack stack, Entity entity, float tickDelta, Color fill, Color line, float lineWidth, boolean throughWalls) {
        List<float[]> quads = capture(entity, tickDelta);
        if (quads == null) {
            Box box = entity.getBoundingBox().offset(entity.getLerpedPos(tickDelta).subtract(entity.getEntityPos()));
            if (fill.getAlpha() > 0) RenderUtil.drawBoxFilled(box, fill, throughWalls);
            if (line.getAlpha() > 0) RenderUtil.drawBox(box, line, lineWidth, throughWalls);
            return;
        }
        drawFill(stack, quads, fill, throughWalls);
        drawLines(quads, line, lineWidth, throughWalls);
    }

    /** The entity's bounding box at its interpolated (render) position. */
    public static Box lerpedBox(Entity entity, float tickDelta) {
        return entity.getBoundingBox().offset(entity.getLerpedPos(tickDelta).subtract(entity.getEntityPos()));
    }

    /** Collects every 4 vertices the model emits as one quad. */
    private static final class QuadCollector implements VertexConsumer {
        private final List<float[]> quads = new ArrayList<>();
        private float[] current = new float[12];
        private int index;

        @Override
        public VertexConsumer vertex(float x, float y, float z) {
            current[index * 3] = x;
            current[index * 3 + 1] = y;
            current[index * 3 + 2] = z;
            if (++index == 4) {
                quads.add(current);
                current = new float[12];
                index = 0;
            }
            return this;
        }

        @Override public VertexConsumer color(int red, int green, int blue, int alpha) { return this; }
        @Override public VertexConsumer color(int argb) { return this; }
        @Override public VertexConsumer texture(float u, float v) { return this; }
        @Override public VertexConsumer overlay(int u, int v) { return this; }
        @Override public VertexConsumer light(int u, int v) { return this; }
        @Override public VertexConsumer normal(float x, float y, float z) { return this; }
        @Override public VertexConsumer lineWidth(float width) { return this; }
    }
}
