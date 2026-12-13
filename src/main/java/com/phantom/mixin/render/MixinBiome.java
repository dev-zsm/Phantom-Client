package com.phantom.mixin.render;

import com.phantom.modules.impl.render.AmbienceModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Ambience Force: the chosen weather (rain / snow / clear) falls in every biome. */
@Mixin(Biome.class)
public class MixinBiome {
    @Inject(method = "getPrecipitation", at = @At("HEAD"), cancellable = true)
    private void phantom$forcePrecipitation(BlockPos pos, int seaLevel, CallbackInfoReturnable<Biome.Precipitation> cir) {
        // Biome is shared with the integrated server: only change what the client renders
        if (!AmbienceModule.on() || !MinecraftClient.getInstance().isOnThread()) return;
        Biome.Precipitation forced = AmbienceModule.INSTANCE.forcedPrecipitation();
        if (forced != null) cir.setReturnValue(forced);
    }
}
