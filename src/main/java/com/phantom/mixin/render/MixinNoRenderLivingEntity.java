package com.phantom.mixin.render;

import com.phantom.modules.impl.render.NoRenderModule;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.feature.ArmorFeatureRenderer;
import net.minecraft.client.render.entity.state.LivingEntityRenderState;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** NoRender Hurt: no red flash on hurt entities. */
@Mixin(LivingEntityRenderer.class)
public class MixinNoRenderLivingEntity {
    @Inject(method = "updateRenderState(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/client/render/entity/state/LivingEntityRenderState;F)V", at = @At("TAIL"))
    private void phantom$noHurtFlash(LivingEntity entity, LivingEntityRenderState state, float tickProgress, CallbackInfo ci) {
        if (NoRenderModule.on() && NoRenderModule.INSTANCE.hurt()) state.hurt = false;
    }

    /** NoRender Armor: worn armor is not drawn. */
    @Mixin(ArmorFeatureRenderer.class)
    public static class Armor {
        @Inject(method = "render", at = @At("HEAD"), cancellable = true)
        private void phantom$noArmor(CallbackInfo ci) {
            if (NoRenderModule.on() && NoRenderModule.INSTANCE.armor()) ci.cancel();
        }
    }
}
