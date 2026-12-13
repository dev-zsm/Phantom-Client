package com.phantom.mixin.render;

import com.phantom.event.impl.render.Render2DEvent;
import com.phantom.util.traits.Util;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fires Render2DEvent after the HUD is drawn (not while the F3 screen is open). */
@Mixin(InGameHud.class)
public class MixinInGameHud {
    @Inject(method = "render", at = @At("RETURN"))
    private void phantom$render(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        if (Util.mc.inGameHud.getDebugHud().shouldShowDebugHud()) return;
        Util.EVENT_BUS.post(new Render2DEvent(context, tickCounter.getTickProgress(true)));
    }
}
