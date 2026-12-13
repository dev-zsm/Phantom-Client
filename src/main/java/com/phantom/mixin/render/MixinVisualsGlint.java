package com.phantom.mixin.render;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.phantom.modules.impl.render.Glint;
import net.minecraft.client.render.TextureTransform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Glint: its Speed replaces the vanilla "Glint Speed" option. */
@Mixin(TextureTransform.class)
public class MixinVisualsGlint {
    @ModifyExpressionValue(method = "getGlintTransformation", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/option/SimpleOption;getValue()Ljava/lang/Object;"))
    private static Object phantom$glintSpeed(Object original) {
        return Glint.active() ? Double.valueOf(Glint.speed()) : original;
    }
}
