package com.phantom.mixin.render;

import com.phantom.modules.impl.render.NoRenderModule;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** NoRender: scoreboard and held item name. */
@Mixin(InGameHud.class)
public class MixinNoRenderHud {
    @Inject(method = "renderScoreboardSidebar(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/client/render/RenderTickCounter;)V", at = @At("HEAD"), cancellable = true)
    private void phantom$scoreboard(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        if (NoRenderModule.on() && NoRenderModule.INSTANCE.scoreBoard()) ci.cancel();
    }

    @Inject(method = "renderHeldItemTooltip", at = @At("HEAD"), cancellable = true)
    private void phantom$heldTooltip(DrawContext context, CallbackInfo ci) {
        if (NoRenderModule.on() && NoRenderModule.INSTANCE.heldTooltips()) ci.cancel();
    }
}
