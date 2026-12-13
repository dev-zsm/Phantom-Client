package com.phantom.mixin.render;

import com.phantom.modules.impl.render.NoRenderModule;
import com.phantom.modules.impl.render.Skybox;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.fog.FogRenderer;
import net.minecraft.client.world.ClientWorld;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

/** Skybox: fog color and fog start / end. */
@Mixin(FogRenderer.class)
public class MixinVisualsFogRenderer {
    @Inject(method = "getFogColor", at = @At("RETURN"), cancellable = true)
    private void phantom$fogColor(Camera camera, float tickProgress, ClientWorld world, int viewDistance, float skyDarkness, CallbackInfoReturnable<Vector4f> cir) {
        Vector4f color = Skybox.fogColor();
        if (color != null) cir.setReturnValue(color);
    }

    /** Args: buffer, pos, color, environmentalStart, environmentalEnd, renderDistanceStart, renderDistanceEnd, skyEnd, cloudEnd. */
    @ModifyArgs(method = "applyFog(Lnet/minecraft/client/render/Camera;ILnet/minecraft/client/render/RenderTickCounter;FLnet/minecraft/client/world/ClientWorld;)Lorg/joml/Vector4f;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/fog/FogRenderer;applyFog(Ljava/nio/ByteBuffer;ILorg/joml/Vector4f;FFFFFF)V"))
    private void phantom$fogRange(Args args) {
        if (NoRenderModule.on() && NoRenderModule.INSTANCE.fog()) {
            for (int i = 3; i <= 8; i++) args.set(i, Float.MAX_VALUE);
            return;
        }
        float[] range = Skybox.fogRange();
        if (range == null) return;
        args.set(3, range[0]);
        args.set(4, range[1]);
        args.set(5, range[0]);
        args.set(6, range[1]);
    }
}
