package com.phantom.mixin.render;

import com.phantom.modules.impl.render.MaceEffect;
import net.minecraft.client.world.WorldEventHandler;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldEvents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** MaceEffect starts at the same moment as the vanilla mace smash particles. */
@Mixin(WorldEventHandler.class)
public class MixinMaceParticles {
    @Inject(method = "processWorldEvent", at = @At("HEAD"))
    private void phantom$maceSmash(int eventId, BlockPos pos, int data, CallbackInfo ci) {
        if (eventId == WorldEvents.SMASH_ATTACK) MaceEffect.onSmashParticles(pos);
    }
}
