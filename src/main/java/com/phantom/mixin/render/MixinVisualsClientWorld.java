package com.phantom.mixin.render;

import com.phantom.modules.impl.render.Skybox;
import net.minecraft.block.Block;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Skybox "Ash" weather: white ash in the air, like the basalt deltas ambient particles. */
@Mixin(ClientWorld.class)
public class MixinVisualsClientWorld {
    private static final float PHANTOM_ASH_CHANCE = 0.118093334F;

    @Inject(method = "randomBlockDisplayTick", at = @At("TAIL"))
    private void phantom$ash(int centerX, int centerY, int centerZ, int radius, Random random, Block block, BlockPos.Mutable pos, CallbackInfo ci) {
        if (!Skybox.ash() || random.nextFloat() > PHANTOM_ASH_CHANCE) return;
        ClientWorld world = (ClientWorld) (Object) this;
        if (!world.getBlockState(pos).isAir()) return;
        world.addParticleClient(ParticleTypes.WHITE_ASH, pos.getX() + random.nextDouble(), pos.getY() + random.nextDouble(), pos.getZ() + random.nextDouble(), 0.0, 0.0, 0.0);
    }
}
