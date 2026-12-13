package com.phantom.mixin.render;

import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.state.LivingEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Lets EntityModels rebuild the transforms vanilla applies before drawing a living entity's model. */
@Mixin(LivingEntityRenderer.class)
public interface LivingEntityRendererInvoker {
    @Invoker("setupTransforms")
    void phantom$setupTransforms(LivingEntityRenderState state, MatrixStack matrices, float bodyYaw, float baseHeight);

    @Invoker("scale")
    void phantom$scale(LivingEntityRenderState state, MatrixStack matrices);
}
