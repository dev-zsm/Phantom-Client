package com.phantom.mixin.christmasgift;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.phantom.addon.christmasgift.modules.Disabler;
import com.phantom.addon.christmasgift.modules.MaceKill;
import com.phantom.addon.christmasgift.modules.TridentFly;
import com.phantom.addon.christmasgift.modules.mace.MaceFlightController;

/**
 * Hooks {@link ClientPlayerEntity} tick stages, movement input, and silent steer rotation sending.
 */
@Mixin(ClientPlayerEntity.class)
public class LocalPlayerMixin {

    @Unique private float tridentfly$posOrigYaw, tridentfly$posOrigPitch;
    @Unique private boolean tridentfly$posApplied;

    @Inject(method = "tick", at = @At("HEAD"))
    private void tridentfly$onTickHead(CallbackInfo ci) {
        if ((Object) this != MinecraftClient.getInstance().player) return;
        MaceFlightController.onPlayerPreTick();
        Disabler.onPlayerPreTickStatic();
        MaceKill.onPlayerPreTickStatic();
        TridentFly tf = TridentFly.getInstance();
        if (tf != null) tf.onPlayerPreTick();
    }

    @Inject(
            method = "tickMovement",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/input/Input;tick()V", shift = At.Shift.AFTER)
    )
    private void tridentfly$onAfterInputTick(CallbackInfo ci) {
        ClientPlayerEntity self = (ClientPlayerEntity) (Object) this;
        if (self == MinecraftClient.getInstance().player) {
            Disabler.applyInputStatic(self);
        }
    }

    @Inject(method = "sendMovementPackets", at = @At("HEAD"))
    private void tridentfly$onSendPositionHead(CallbackInfo ci) {
        tridentfly$posApplied = false;
        ClientPlayerEntity self = (ClientPlayerEntity) (Object) this;
        if (self != MinecraftClient.getInstance().player) return;
        MaceKill.onWalkingUpdatePreStatic();
        Disabler.onMovementPreStatic();
        if (Disabler.isSteeringStatic()) {
            tridentfly$posOrigYaw = self.getYaw();
            tridentfly$posOrigPitch = self.getPitch();
            self.setYaw(Disabler.getSteerYawStatic());
            self.setPitch(Disabler.getSteerPitchStatic(tridentfly$posOrigPitch));
            tridentfly$posApplied = true;
        }
    }

    @Inject(method = "sendMovementPackets", at = @At("RETURN"))
    private void tridentfly$onSendPositionReturn(CallbackInfo ci) {
        ClientPlayerEntity self = (ClientPlayerEntity) (Object) this;
        if (tridentfly$posApplied) {
            tridentfly$posApplied = false;
            self.setYaw(tridentfly$posOrigYaw);
            self.setPitch(tridentfly$posOrigPitch);
        }
        if (self == MinecraftClient.getInstance().player) {
            Disabler.onMovementPostStatic();
            TridentFly tf = TridentFly.getInstance();
            if (tf != null) tf.onPlayerPostTick();
        }
    }
}
