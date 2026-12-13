package com.phantom.mixin.render;

import com.phantom.modules.impl.render.Chams;
import com.phantom.modules.impl.render.NoRenderModule;
import com.phantom.modules.impl.render.Shaders;
import net.minecraft.client.render.Frustum;
import net.minecraft.client.render.entity.EntityRenderManager;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Chams / Shaders with Texture off: the vanilla model of their targets is not drawn. */
@Mixin(EntityRenderManager.class)
public class MixinVisualsEntityRenderManager {
    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private <E extends Entity> void phantom$hideModel(E entity, Frustum frustum, double x, double y, double z, CallbackInfoReturnable<Boolean> cir) {
        if (NoRenderModule.on() && NoRenderModule.INSTANCE.hidesEntity(entity)) cir.setReturnValue(false);
        else if (Chams.hidesModel(entity) || Shaders.hidesModel(entity)) cir.setReturnValue(false);
    }
}
