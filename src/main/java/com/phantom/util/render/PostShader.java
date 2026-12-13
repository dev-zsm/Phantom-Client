package com.phantom.util.render;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.vertex.VertexFormat.DrawMode;
import com.phantom.Phantom;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderSetup;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormats;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL20C;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/**
 * A full-screen GLSL pass (what Hachimi did with Satin): the program is compiled from
 * {@code assets/phantom/glsl/<name>.vsh/.fsh}, and {@link #draw} draws a screen quad through a vanilla render layer
 * whose program is swapped for ours right before the GL draw call (MixinGlCommandEncoder), so it lands on the
 * current output (the main framebuffer) with normal alpha blending.
 */
public final class PostShader {
    public static final RenderPipeline PIPELINE = RenderPipeline.builder(RenderPipelines.TRANSFORMS_AND_PROJECTION_SNIPPET)
            .withLocation("pipeline/phantom_post_quad")
            .withVertexShader("core/position")
            .withFragmentShader("core/position")
            .withVertexFormat(VertexFormats.POSITION, DrawMode.QUADS)
            .withBlend(BlendFunction.TRANSLUCENT)
            .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
            .withDepthWrite(false)
            .withCull(false)
            .build();
    private static final RenderLayer LAYER = RenderLayer.of("phantom_post_quad", RenderSetup.builder(PIPELINE).build());

    /** The pass being drawn right now (read by the GL hook). */
    private static PostShader pending;

    private final String name;
    private int program = -1;
    private boolean failed;
    private final Object2IntOpenHashMap<String> locations = new Object2IntOpenHashMap<>();
    private Consumer<PostShader> uniforms = shader -> {};
    private final int[] textureIds = new int[4];
    // saved GL state, restored after the draw
    private int savedProgram;
    private int savedActiveTexture;
    private final int[] savedBindings = new int[4];

    public PostShader(String name) {
        this.name = name;
    }

    /** Draws the pass over the whole screen. Textures go to units 12..15 (index 0..3 in {@link #texture}). */
    public void draw(Consumer<PostShader> uniformSetter) {
        if (!ensureCompiled()) return;
        this.uniforms = uniformSetter;
        BufferBuilder buffer = Tessellator.getInstance().begin(DrawMode.QUADS, VertexFormats.POSITION);
        buffer.vertex(-1.0F, -1.0F, 0.0F);
        buffer.vertex(1.0F, -1.0F, 0.0F);
        buffer.vertex(1.0F, 1.0F, 0.0F);
        buffer.vertex(-1.0F, 1.0F, 0.0F);
        pending = this;
        try {
            LAYER.draw(buffer.end());
        } finally {
            pending = null;
        }
    }

    // ------------------------------------------------------------------ called by MixinGlCommandEncoder
    public static PostShader pending() {
        return pending;
    }

    public void bindBeforeDraw() {
        savedProgram = GL11C.glGetInteger(GL20C.GL_CURRENT_PROGRAM);
        savedActiveTexture = GL11C.glGetInteger(GL13C.GL_ACTIVE_TEXTURE);
        GL20C.glUseProgram(program);
        java.util.Arrays.fill(textureIds, 0);
        uniforms.accept(this);
        for (int i = 0; i < textureIds.length; i++) {
            GL13C.glActiveTexture(GL13C.GL_TEXTURE12 + i);
            savedBindings[i] = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
            if (textureIds[i] != 0) GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, textureIds[i]);
        }
        GL13C.glActiveTexture(savedActiveTexture);
    }

    public void restoreAfterDraw() {
        for (int i = 0; i < textureIds.length; i++) {
            GL13C.glActiveTexture(GL13C.GL_TEXTURE12 + i);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, savedBindings[i]);
        }
        GL13C.glActiveTexture(savedActiveTexture);
        GL20C.glUseProgram(savedProgram);
    }

    // ------------------------------------------------------------------ uniforms (only valid inside the setter)
    public void texture(String uniform, int slot, int glTextureId) {
        textureIds[slot] = glTextureId;
        GL20C.glUniform1i(location(uniform), 12 + slot);
    }

    public void set(String uniform, float value) {
        GL20C.glUniform1f(location(uniform), value);
    }

    public void set(String uniform, int value) {
        GL20C.glUniform1i(location(uniform), value);
    }

    public void set(String uniform, boolean value) {
        GL20C.glUniform1i(location(uniform), value ? 1 : 0);
    }

    public void set(String uniform, float x, float y) {
        GL20C.glUniform2f(location(uniform), x, y);
    }

    public void set(String uniform, java.awt.Color color) {
        GL20C.glUniform4f(location(uniform), color.getRed() / 255.0F, color.getGreen() / 255.0F, color.getBlue() / 255.0F, color.getAlpha() / 255.0F);
    }

    public void set(String uniform, float r, float g, float b, float a) {
        GL20C.glUniform4f(location(uniform), r, g, b, a);
    }

    private int location(String uniform) {
        return locations.computeIfAbsent(uniform, (String u) -> GL20C.glGetUniformLocation(program, u));
    }

    // ------------------------------------------------------------------ compile
    private boolean ensureCompiled() {
        if (program != -1) return true;
        if (failed) return false;
        try {
            int vertex = compile(GL20C.GL_VERTEX_SHADER, read("post.vsh"));
            int fragment = compile(GL20C.GL_FRAGMENT_SHADER, read(name + ".fsh"));
            int id = GL20C.glCreateProgram();
            GL20C.glAttachShader(id, vertex);
            GL20C.glAttachShader(id, fragment);
            GL20C.glBindAttribLocation(id, 0, "Position");
            GL20C.glLinkProgram(id);
            GL20C.glDeleteShader(vertex);
            GL20C.glDeleteShader(fragment);
            if (GL20C.glGetProgrami(id, GL20C.GL_LINK_STATUS) == 0) {
                String log = GL20C.glGetProgramInfoLog(id);
                GL20C.glDeleteProgram(id);
                throw new IllegalStateException("link: " + log);
            }
            program = id;
            return true;
        } catch (Exception e) {
            failed = true;
            Phantom.LOGGER.error("Could not compile the {} shader", name, e);
            return false;
        }
    }

    private static int compile(int type, String source) {
        int id = GL20C.glCreateShader(type);
        GL20C.glShaderSource(id, source);
        GL20C.glCompileShader(id);
        if (GL20C.glGetShaderi(id, GL20C.GL_COMPILE_STATUS) == 0) {
            String log = GL20C.glGetShaderInfoLog(id);
            GL20C.glDeleteShader(id);
            throw new IllegalStateException(log);
        }
        return id;
    }

    private static String read(String file) throws IOException {
        try (InputStream in = PostShader.class.getResourceAsStream("/assets/phantom/glsl/" + file)) {
            if (in == null) throw new IOException("missing /assets/phantom/glsl/" + file);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
