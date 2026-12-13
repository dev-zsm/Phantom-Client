package com.phantom.mixin.render;

import com.phantom.modules.impl.render.NameTagsModule;
import com.phantom.modules.impl.render.NoRenderModule;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.state.EntityRenderState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla name tags go away for players while NameTags draws its own, or for everyone with NoRender NameTags. */
@Mixin(EntityRenderer.class)
public class MixinNoRenderEntities {
    @Inject(method = "updateRenderState(Lnet/minecraft/entity/Entity;Lnet/minecraft/client/render/entity/state/EntityRenderState;F)V", at = @At("TAIL"))
    private void phantom$hideLabel(Entity entity, EntityRenderState state, float tickProgress, CallbackInfo ci) {
        boolean noRender = NoRenderModule.on() && NoRenderModule.INSTANCE.nameTags();
        boolean nameTags = entity instanceof PlayerEntity && NameTagsModule.INSTANCE != null && NameTagsModule.INSTANCE.hidesVanillaTags();
        if (noRender || nameTags) {
            state.displayName = null;
            state.nameLabelPos = null;
        }
    }
}
