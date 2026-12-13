package com.phantom.mixin.render;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.phantom.event.impl.render.Render3DEvent;
import com.phantom.util.render.MatrixCapture;
import com.phantom.util.traits.Util;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.util.memory.ObjectAllocator;
import net.minecraft.util.math.RotationAxis;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fires Render3DEvent after the world is drawn, with a camera-rotated matrix stack. */
@Mixin(WorldRenderer.class)
public class MixinWorldRenderer {
    @Inject(method = "render", at = @At("RETURN"))
    private void phantom$render(ObjectAllocator allocator, RenderTickCounter tickCounter, boolean renderBlockOutline,
                                Camera camera, Matrix4f positionMatrix, Matrix4f matrix4f, Matrix4f projectionMatrix,
                                GpuBufferSlice fogBuffer, Vector4f fogColor, boolean renderSky, CallbackInfo ci) {
        MatrixCapture.projection = new Matrix4f(projectionMatrix);
        MatrixCapture.view = new Matrix4f(positionMatrix);
        MatrixStack stack = new MatrixStack();
        stack.push();
        stack.multiply(RotationAxis.POSITIVE_X.rotationDegrees(Util.mc.gameRenderer.getCamera().getPitch()));
        stack.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(Util.mc.gameRenderer.getCamera().getYaw() + 180.0F));
        Util.EVENT_BUS.post(new Render3DEvent(stack, tickCounter.getTickProgress(true)));
        stack.pop();
    }
}
