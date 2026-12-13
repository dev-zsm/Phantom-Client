package com.phantom.mixin.render;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.phantom.modules.impl.render.Skybox;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.FrameGraphBuilder;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.render.state.WorldRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Skybox: sky color and cloud color. */
@Mixin(WorldRenderer.class)
public class MixinVisualsWorldRenderer {
    @Shadow @Final private WorldRenderState worldRenderState;

    @Inject(method = "renderSky", at = @At("HEAD"))
    private void phantom$skyColor(FrameGraphBuilder frameGraphBuilder, Camera camera, GpuBufferSlice fogBuffer, CallbackInfo ci) {
        Integer color = Skybox.skyColor();
        if (color != null) worldRenderState.skyRenderState.skyColor = color;
    }

    @ModifyArg(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/WorldRenderer;renderClouds(Lnet/minecraft/client/render/FrameGraphBuilder;Lnet/minecraft/client/option/CloudRenderMode;Lnet/minecraft/util/math/Vec3d;JFIF)V"), index = 5)
    private int phantom$cloudColor(int color) {
        Integer custom = Skybox.cloudColor();
        return custom != null ? custom : color;
    }
}
