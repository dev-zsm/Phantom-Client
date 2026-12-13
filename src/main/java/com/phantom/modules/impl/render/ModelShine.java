package com.phantom.modules.impl.render;

import com.mojang.blaze3d.vertex.VertexFormat.DrawMode;
import com.phantom.util.render.Layers;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import org.joml.Matrix4f;

import java.awt.Color;
import java.util.List;

/** The "Shine" of Chams / PopChams: a bright band sweeping across the model, like the enchantment glint. */
final class ModelShine {
    private ModelShine() {
    }

    static void draw(MatrixStack stack, List<float[]> quads, Color base, float time) {
        if (quads == null || quads.isEmpty()) return;
        Matrix4f matrix = stack.peek().getPositionMatrix();
        float r = Math.min(1.0F, base.getRed() / 255.0F + 0.35F);
        float g = Math.min(1.0F, base.getGreen() / 255.0F + 0.35F);
        float b = Math.min(1.0F, base.getBlue() / 255.0F + 0.35F);
        BufferBuilder buffer = Tessellator.getInstance().begin(DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        for (float[] q : quads) {
            for (int i = 0; i < 12; i += 3) {
                float x = q[i], y = q[i + 1], z = q[i + 2];
                // diagonal stripes moving up the model
                float band = MathHelper.sin((x + y * 1.6F + z) * 3.0F - time * 4.0F);
                float alpha = Math.max(0.0F, band) * 0.45F;
                buffer.vertex(matrix, x, y, z).color(r, g, b, alpha);
            }
        }
        Layers.quads().draw(buffer.end());
    }
}
