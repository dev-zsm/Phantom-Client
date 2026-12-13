package com.phantom.mixin.render;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.phantom.modules.impl.render.NoRenderModule;
import net.minecraft.block.enums.CameraSubmersionType;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleManager;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.FrameGraphBuilder;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.WorldBorderRendering;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.render.fog.StatusEffectFogModifier;
import net.minecraft.client.render.state.WorldBorderRenderState;
import net.minecraft.client.render.state.WorldRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** NoRender, the world: block breaking, sky, world border, particles, blindness / darkness fog. */
@Mixin(WorldRenderer.class)
public class MixinNoRenderWorld {
    @Inject(method = "renderBlockDamage", at = @At("HEAD"), cancellable = true)
    private void phantom$blockDamage(MatrixStack matrices, VertexConsumerProvider.Immediate immediate, WorldRenderState renderStates, CallbackInfo ci) {
        if (NoRenderModule.on() && NoRenderModule.INSTANCE.blockBreaking()) ci.cancel();
    }

    @Inject(method = "renderSky", at = @At("HEAD"), cancellable = true)
    private void phantom$sky(FrameGraphBuilder frameGraphBuilder, Camera camera, GpuBufferSlice fogBuffer, CallbackInfo ci) {
        if (NoRenderModule.on() && NoRenderModule.INSTANCE.sky()) ci.cancel();
    }

    @Mixin(WorldBorderRendering.class)
    public static class Border {
        @Inject(method = "render", at = @At("HEAD"), cancellable = true)
        private void phantom$noWorldBorder(WorldBorderRenderState state, Vec3d cameraPos, double viewDistanceBlocks, double farPlaneDistance, CallbackInfo ci) {
            if (NoRenderModule.on() && NoRenderModule.INSTANCE.worldBorder()) ci.cancel();
        }
    }

    @Mixin(ParticleManager.class)
    public static class Particles {
        @Inject(method = "addParticle(Lnet/minecraft/particle/ParticleEffect;DDDDDD)Lnet/minecraft/client/particle/Particle;", at = @At("HEAD"), cancellable = true)
        private void phantom$filterType(ParticleEffect parameters, double x, double y, double z, double vx, double vy, double vz, CallbackInfoReturnable<Particle> cir) {
            if (NoRenderModule.on() && NoRenderModule.INSTANCE.hidesParticle(parameters.getType())) cir.setReturnValue(null);
        }
    }

    @Mixin(StatusEffectFogModifier.class)
    public static class EffectFog {
        @Inject(method = "shouldApply", at = @At("RETURN"), cancellable = true)
        private void phantom$skipEffect(CameraSubmersionType submersionType, Entity cameraEntity, CallbackInfoReturnable<Boolean> cir) {
            if (cir.getReturnValue() && NoRenderModule.on() && NoRenderModule.INSTANCE.hidesEffect(((StatusEffectFogModifier) (Object) this).getStatusEffect())) {
                cir.setReturnValue(false);
            }
        }
    }
}
