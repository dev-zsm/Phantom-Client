package com.phantom.mixin.christmasgift;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.phantom.addon.christmasgift.modules.Disabler;
import com.phantom.addon.christmasgift.modules.TridentFly;

/**
 * Hooks fall-flying and air/fluid travel for {@link TridentFly} and {@link Disabler}.
 */
@Mixin(LivingEntity.class)
public class LivingEntityMixin {

    @Unique private float tridentfly$travelOrigYaw, tridentfly$travelOrigPitch;
    @Unique private boolean tridentfly$travelApplied;

    @Inject(method = {"travelMidAir", "travelInFluid"}, at = @At("HEAD"), cancellable = true)
    private void tridentfly$onDisablerTravel(Vec3d movementInput, CallbackInfo ci) {
        if ((Object) this == MinecraftClient.getInstance().player && Disabler.handleTravelStatic()) {
            ci.cancel();
        }
    }

    @Inject(method = "travel", at = @At("HEAD"))
    private void tridentfly$onTravelHead(Vec3d movementInput, CallbackInfo ci) {
        tridentfly$travelApplied = false;
        LivingEntity self = (LivingEntity) (Object) this;
        if (self == MinecraftClient.getInstance().player && Disabler.isSteeringStatic()) {
            tridentfly$travelOrigYaw = self.getYaw();
            tridentfly$travelOrigPitch = self.getPitch();
            self.setYaw(Disabler.getSteerYawStatic());
            self.setPitch(Disabler.getSteerPitchStatic(tridentfly$travelOrigPitch));
            tridentfly$travelApplied = true;
        }
    }

    @Inject(method = "travel", at = @At("RETURN"))
    private void tridentfly$onTravelReturn(Vec3d movementInput, CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (tridentfly$travelApplied) {
            tridentfly$travelApplied = false;
            self.setYaw(tridentfly$travelOrigYaw);
            self.setPitch(tridentfly$travelOrigPitch);
        }
    }

    @Inject(method = "travelGliding", at = @At("HEAD"), cancellable = true)
    private void tridentfly$onTravelFallFlyingHead(Vec3d movementInput, CallbackInfo ci) {
        if ((Object) this != MinecraftClient.getInstance().player) return;
        TridentFly tf = TridentFly.getInstance();
        if (tf == null) return;
        if (tf.handleHoverTravel()) {
            ci.cancel();
            return;
        }
        tf.beginSteeringTravel();
    }

    @Inject(method = "travelGliding", at = @At("RETURN"))
    private void tridentfly$onTravelFallFlyingReturn(Vec3d movementInput, CallbackInfo ci) {
        if ((Object) this != MinecraftClient.getInstance().player) return;
        TridentFly tf = TridentFly.getInstance();
        if (tf != null) tf.endSteeringTravel();
    }
}
