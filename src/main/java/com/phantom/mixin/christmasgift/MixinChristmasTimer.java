package com.phantom.mixin.christmasgift;

import com.phantom.addon.christmasgift.util.GameTimer;
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** GameTimer: scales the ticks that pass each frame (same hook as Meteor's Timer). */
@Mixin(RenderTickCounter.Dynamic.class)
public class MixinChristmasTimer {
    @Shadow
    private float dynamicDeltaTicks;

    @Inject(method = "beginRenderTick(J)I", at = @At(value = "FIELD", target = "Lnet/minecraft/client/render/RenderTickCounter$Dynamic;lastTimeMillis:J", opcode = org.objectweb.asm.Opcodes.PUTFIELD))
    private void phantom$timer(long timeMillis, CallbackInfoReturnable<Integer> cir) {
        float multiplier = GameTimer.multiplier();
        if (multiplier != 1.0F) dynamicDeltaTicks *= multiplier;
    }
}
