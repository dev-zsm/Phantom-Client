package com.phantom.mixin.entity;

import com.phantom.Phantom;
import com.phantom.manager.RotationManager;
import com.phantom.modules.impl.movement.VelocityModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Makes the local player's look vector follow the RotationManager while it is rotating. */
@Mixin(Entity.class)
public class MixinEntity {
    @Inject(method = "getRotationVector()Lnet/minecraft/util/math/Vec3d;", at = @At("HEAD"), cancellable = true)
    private void phantom$spoofLookAngle(CallbackInfoReturnable<Vec3d> cir) {
        Entity self = (Entity) (Object) this;
        if (self != MinecraftClient.getInstance().player) return;
        RotationManager rm = Phantom.ROTATION_MANAGER;
        if (rm != null && rm.isMoveFixEnabled() && rm.isRotating()) {
            cir.setReturnValue(self.getRotationVector(rm.getRotationPitch(), rm.getRotationYaw()));
        }
    }

    // Velocity (Pagon): entities do not push the local player
    @Inject(method = "pushAwayFrom", at = @At("HEAD"), cancellable = true, require = 0)
    private void phantom$cancelEntityPush(Entity other, CallbackInfo ci) {
        ClientPlayerEntity localPlayer = MinecraftClient.getInstance().player;
        if (localPlayer == null) return;
        Entity self = (Entity) (Object) this;
        if (self != localPlayer && other != localPlayer) return;

        VelocityModule velocity = Phantom.MODULE_MANAGER.getModuleByClass(VelocityModule.class);
        if (velocity != null && velocity.isEnabled() && velocity.entity.getValue()) {
            ci.cancel();
        }
    }
}
