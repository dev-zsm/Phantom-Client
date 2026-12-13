package com.phantom.mixin.christmasgift;

import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.phantom.addon.christmasgift.modules.MaceKill;

/**
 * Routes manual player attacks through {@link MaceKill#onManualAttack(PlayerEntity, Entity)}.
 */
@Mixin(ClientPlayerInteractionManager.class)
public class MultiPlayerGameModeMixin {

    @Inject(method = "attackEntity", at = @At("HEAD"), cancellable = true)
    private void tridentfly$onAttack(PlayerEntity player, Entity target, CallbackInfo ci) {
        if (MaceKill.onManualAttack(player, target)) {
            ci.cancel();
        }
    }
}
