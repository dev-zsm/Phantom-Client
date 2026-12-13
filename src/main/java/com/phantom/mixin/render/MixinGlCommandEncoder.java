package com.phantom.mixin.render;

import com.mojang.blaze3d.vertex.VertexFormat.IndexType;
import com.phantom.modules.impl.render.Chams;
import com.phantom.util.render.PostShader;
import net.minecraft.client.gl.CompiledShaderPipeline;
import net.minecraft.client.gl.GlCommandEncoder;
import net.minecraft.client.gl.RenderPassImpl;
import org.lwjgl.opengl.GL11C;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Right around the GL draw call of a render pass: swaps in the program of a {@link PostShader} (Shaders, Chams
 * bloom), and squeezes the depth of the Chams "through walls" model layer so it shows over the world.
 */
@Mixin(GlCommandEncoder.class)
public class MixinGlCommandEncoder {
    @Unique
    private PostShader phantom$activePost;
    @Unique
    private boolean phantom$xray;

    @Inject(method = "drawObjectWithRenderPass", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/opengl/GlStateManager;_drawElements(IIIJ)V"))
    private void phantom$beforeElements(RenderPassImpl pass, int a, int b, int c, IndexType indexType, CompiledShaderPipeline pipeline, int d, CallbackInfo ci) {
        phantom$before(pipeline);
    }

    @Inject(method = "drawObjectWithRenderPass", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/opengl/GlStateManager;_drawArrays(III)V"))
    private void phantom$beforeArrays(RenderPassImpl pass, int a, int b, int c, IndexType indexType, CompiledShaderPipeline pipeline, int d, CallbackInfo ci) {
        phantom$before(pipeline);
    }

    @Inject(method = "drawObjectWithRenderPass", at = @At("TAIL"))
    private void phantom$after(RenderPassImpl pass, int a, int b, int c, IndexType indexType, CompiledShaderPipeline pipeline, int d, CallbackInfo ci) {
        if (phantom$activePost != null) {
            phantom$activePost.restoreAfterDraw();
            phantom$activePost = null;
        }
        if (phantom$xray) {
            GL11C.glDepthRange(0.0, 1.0);
            phantom$xray = false;
        }
    }

    @Unique
    private void phantom$before(CompiledShaderPipeline pipeline) {
        if (pipeline.info() == PostShader.PIPELINE && PostShader.pending() != null) {
            phantom$activePost = PostShader.pending();
            phantom$activePost.bindBeforeDraw();
        } else if (Chams.isXrayPipeline(pipeline.info())) {
            // the model keeps its own depth order but sits in front of everything else
            GL11C.glDepthRange(0.0, 0.02);
            phantom$xray = true;
        }
    }
}
