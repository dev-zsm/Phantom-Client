package com.phantom.mixin.render;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.phantom.modules.impl.render.Chams;
import com.phantom.util.render.ChamsRenderState;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.state.LivingEntityRenderState;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Chams Texture + ThroughWalls: the textured model of a target uses a layer drawn over the world. */
@Mixin(LivingEntityRenderer.class)
public abstract class MixinVisualsLivingEntityRenderer<T extends LivingEntity, S extends LivingEntityRenderState> {
    @Shadow
    public abstract net.minecraft.util.Identifier getTexture(S state);

    @Inject(method = "updateRenderState(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/client/render/entity/state/LivingEntityRenderState;F)V", at = @At("TAIL"))
    private void phantom$markChams(T entity, S state, float tickProgress, CallbackInfo ci) {
        ((ChamsRenderState) state).phantom$setChamsXray(Chams.xrayModel(entity));
    }

    @ModifyReturnValue(method = "getRenderLayer", at = @At("RETURN"))
    private RenderLayer phantom$xrayLayer(RenderLayer original, S state, boolean showBody, boolean translucent, boolean showOutline) {
        if (original == null || !showBody || translucent || !((ChamsRenderState) state).phantom$isChamsXray()) return original;
        return Chams.xrayLayer(getTexture(state));
    }
}
