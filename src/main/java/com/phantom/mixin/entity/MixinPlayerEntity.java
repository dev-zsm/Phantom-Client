package com.phantom.mixin.entity;

import com.phantom.Phantom;
import com.phantom.modules.impl.movement.VelocityModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerEntity.class)
public class MixinPlayerEntity {
    // Velocity (Pagon): flowing liquids do not push the local player
    @Inject(method = "isPushedByFluids", at = @At("HEAD"), cancellable = true, require = 0)
    private void phantom$cancelLiquidPush(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this != MinecraftClient.getInstance().player) return;

        VelocityModule velocity = Phantom.MODULE_MANAGER.getModuleByClass(VelocityModule.class);
        if (velocity != null && velocity.isEnabled() && velocity.liquid.getValue()) {
            cir.setReturnValue(false);
        }
    }
}
