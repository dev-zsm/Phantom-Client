package com.phantom.mixin.entity;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.phantom.Phantom;
import com.phantom.api.FakeFlyApi;
import com.phantom.manager.RotationManager;
import com.phantom.modules.impl.movement.SprintModule;
import com.phantom.util.traits.Util;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Movement uses the spoofed rotation while rotating; FakeFly can cancel travel and jumps. */
@Mixin(LivingEntity.class)
public class MixinLivingEntity {
    @Unique
    private float phantom$origYaw;
    @Unique
    private float phantom$origPitch;
    @Unique
    private boolean phantom$applied;

    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void phantom$travelHead(Vec3d movementInput, CallbackInfo ci) {
        phantom$applied = false;
        LivingEntity self = (LivingEntity) (Object) this;
        if (self != Util.mc.player || Phantom.MODULE_MANAGER == null) return;

        FakeFlyApi fakeFly = Phantom.MODULE_MANAGER.getModuleByInterface(FakeFlyApi.class);
        if (fakeFly != null && fakeFly.isEnabled() && fakeFly.shouldCancelTravel()) {
            ci.cancel();
        } else if (phantom$spoofing()) {
            phantom$origYaw = self.getYaw();
            phantom$origPitch = self.getPitch();
            self.setYaw(Phantom.ROTATION_MANAGER.getRotationYaw());
            self.setPitch(Phantom.ROTATION_MANAGER.getRotationPitch());
            phantom$applied = true;
        }
    }

    @Inject(method = "travel", at = @At("RETURN"))
    private void phantom$travelReturn(Vec3d movementInput, CallbackInfo ci) {
        if (!phantom$applied) return;
        phantom$applied = false;
        LivingEntity self = (LivingEntity) (Object) this;
        self.setYaw(phantom$origYaw);
        self.setPitch(phantom$origPitch);
    }

    @ModifyExpressionValue(method = "jump", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/LivingEntity;getYaw()F"))
    private float phantom$jumpYaw(float original) {
        if ((Object) this != Util.mc.player) return original;
        if (phantom$spoofing()) return Phantom.ROTATION_MANAGER.getRotationYaw();
        // Sprint JumpFix (Shoreline): the sprint-jump boost goes the way we move in Rage modes
        SprintModule sprint = Phantom.MODULE_MANAGER == null ? null : Phantom.MODULE_MANAGER.getModuleByClass(SprintModule.class);
        float jumpYaw = sprint != null ? sprint.getJumpYaw(original) : Float.NaN;
        return Float.isNaN(jumpYaw) ? original : jumpYaw;
    }

    @Inject(method = "jump", at = @At("HEAD"), cancellable = true)
    private void phantom$fakeFlyJump(CallbackInfo ci) {
        if ((Object) this != Util.mc.player || Phantom.MODULE_MANAGER == null) return;
        FakeFlyApi fakeFly = Phantom.MODULE_MANAGER.getModuleByInterface(FakeFlyApi.class);
        if (fakeFly != null && fakeFly.isEnabled() && fakeFly.shouldCancelJump()) ci.cancel();
    }

    @Unique
    private boolean phantom$spoofing() {
        RotationManager rm = Phantom.ROTATION_MANAGER;
        return rm != null && rm.isMoveFixEnabled() && rm.isRotating();
    }
}
