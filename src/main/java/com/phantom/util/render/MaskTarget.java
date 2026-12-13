package com.phantom.util.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.VertexFormat.DrawMode;
import com.phantom.util.traits.Util;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gl.SimpleFramebuffer;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderSetup;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.texture.GlTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

import java.awt.Color;
import java.util.List;

/**
 * An off-screen buffer the size of the window where shapes are drawn as flat colors (the "silhouettes" Shaders and
 * the Chams bloom read). Draw between {@link #begin()} and {@link #end()}: vanilla render layers write to it instead
 * of the main framebuffer.
 */
public final class MaskTarget implements Util {
    /** Flat color, own depth (shapes hide each other), no blending: the mask keeps exact colors. */
    private static final RenderPipeline PIPELINE = RenderPipeline.builder(RenderPipelines.POSITION_COLOR_SNIPPET)
            .withLocation("pipeline/phantom_mask")
            .withVertexFormat(VertexFormats.POSITION_COLOR, DrawMode.QUADS)
            .withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST)
            .withDepthWrite(true)
            .withoutBlend()
            .withCull(false)
            .build();
    private static final RenderLayer LAYER = RenderLayer.of("phantom_mask", RenderSetup.builder(PIPELINE).build());

    private final String name;
    private SimpleFramebuffer framebuffer;
    private GpuTextureView savedColor;
    private GpuTextureView savedDepth;
    private boolean drawn;

    public MaskTarget(String name) {
        this.name = name;
    }

    /** Clears the mask and sends the next draws to it. */
    public void begin() {
        int width = mc.getWindow().getFramebufferWidth();
        int height = mc.getWindow().getFramebufferHeight();
        if (framebuffer == null) {
            framebuffer = new SimpleFramebuffer("phantom_" + name, width, height, true);
        } else if (framebuffer.textureWidth != width || framebuffer.textureHeight != height) {
            framebuffer.resize(width, height);
        }
        RenderSystem.getDevice().createCommandEncoder()
                .clearColorAndDepthTextures(framebuffer.getColorAttachment(), 0, framebuffer.getDepthAttachment(), 1.0);
        savedColor = RenderSystem.outputColorTextureOverride;
        savedDepth = RenderSystem.outputDepthTextureOverride;
        RenderSystem.outputColorTextureOverride = framebuffer.getColorAttachmentView();
        RenderSystem.outputDepthTextureOverride = framebuffer.getDepthAttachmentView();
        drawn = false;
    }

    /** Back to the normal output. */
    public void end() {
        RenderSystem.outputColorTextureOverride = savedColor;
        RenderSystem.outputDepthTextureOverride = savedDepth;
    }

    /** True if something was drawn since {@link #begin()}. */
    public boolean hasContent() {
        return drawn;
    }

    public int textureId() {
        return framebuffer == null ? 0 : ((GlTexture) framebuffer.getColorAttachment()).getGlId();
    }

    /** Camera-relative quads (12 floats each, as {@link EntityModels#capture} gives them) in one color. */
    public void quads(MatrixStack stack, List<float[]> quads, Color color) {
        if (quads == null || quads.isEmpty()) return;
        Matrix4f matrix = stack.peek().getPositionMatrix();
        BufferBuilder buffer = Tessellator.getInstance().begin(DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        int argb = color.getRGB() | 0xFF000000;
        for (float[] q : quads) {
            for (int i = 0; i < 12; i += 3) buffer.vertex(matrix, q[i], q[i + 1], q[i + 2]).color(argb);
        }
        LAYER.draw(buffer.end());
        drawn = true;
    }

    /** A world-space box in one color. */
    public void box(MatrixStack stack, Box box, Color color) {
        Vec3d cam = mc.gameRenderer.getCamera().getCameraPos();
        float x1 = (float) (box.minX - cam.x), y1 = (float) (box.minY - cam.y), z1 = (float) (box.minZ - cam.z);
        float x2 = (float) (box.maxX - cam.x), y2 = (float) (box.maxY - cam.y), z2 = (float) (box.maxZ - cam.z);
        quads(stack, List.of(
                new float[]{x1, y1, z1, x2, y1, z1, x2, y1, z2, x1, y1, z2},
                new float[]{x1, y2, z1, x1, y2, z2, x2, y2, z2, x2, y2, z1},
                new float[]{x1, y1, z1, x1, y2, z1, x2, y2, z1, x2, y1, z1},
                new float[]{x1, y1, z2, x2, y1, z2, x2, y2, z2, x1, y2, z2},
                new float[]{x1, y1, z1, x1, y1, z2, x1, y2, z2, x1, y2, z1},
                new float[]{x2, y1, z1, x2, y2, z1, x2, y2, z2, x2, y1, z2}), color);
    }
}
