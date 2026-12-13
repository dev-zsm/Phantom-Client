package com.phantom.mixin.render;

import com.phantom.util.render.ChamsRenderState;
import net.minecraft.client.render.entity.state.LivingEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(LivingEntityRenderState.class)
public class MixinChamsRenderState implements ChamsRenderState {
    @Unique
    private boolean phantom$chamsXray;

    @Override
    public boolean phantom$isChamsXray() {
        return phantom$chamsXray;
    }

    @Override
    public void phantom$setChamsXray(boolean xray) {
        phantom$chamsXray = xray;
    }
}
