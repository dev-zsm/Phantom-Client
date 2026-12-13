package com.phantom.mixin.render;

import com.phantom.modules.impl.client.CapeModule;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.entity.PlayerLikeEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Cape module: swaps in the Phantom cape / elytra textures (player animations are in the Zio AvatarRendererMixin). */
@Mixin(PlayerEntityRenderer.class)
public class MixinPlayerEntityRenderer {
    @Inject(method = "updateRenderState(Lnet/minecraft/entity/PlayerLikeEntity;Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;F)V", at = @At("TAIL"))
    private void phantom$cape(PlayerLikeEntity entity, PlayerEntityRenderState state, float tickProgress, CallbackInfo ci) {
        if (!CapeModule.appliesTo(entity) || state.skinTextures == null) return;
        state.skinTextures = CapeModule.apply(state.skinTextures);
        if (CapeModule.forceVisible()) state.capeVisible = true;
    }
}
