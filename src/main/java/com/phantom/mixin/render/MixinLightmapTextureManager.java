package com.phantom.mixin.render;

import com.phantom.modules.impl.render.AmbienceModule;
import net.minecraft.client.render.LightmapTextureManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Ambience Sky: overrides the sky light factor written into the lightmap uniforms (2nd float). */
@Mixin(LightmapTextureManager.class)
public class MixinLightmapTextureManager {
    @ModifyArg(method = "update", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/buffers/Std140Builder;putFloat(F)Lcom/mojang/blaze3d/buffers/Std140Builder;", ordinal = 1))
    private float phantom$skyLight(float skyFactor) {
        if (!AmbienceModule.on()) return skyFactor;
        float forced = AmbienceModule.INSTANCE.skyLight();
        return forced >= 0.0F ? forced : skyFactor;
    }
}
