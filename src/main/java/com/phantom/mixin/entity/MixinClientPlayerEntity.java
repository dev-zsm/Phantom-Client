package com.phantom.mixin.entity;

import com.phantom.Phantom;
import com.phantom.event.impl.entity.player.MoveEvent;
import com.phantom.event.impl.entity.player.PreTickEvent;
import com.phantom.event.impl.entity.player.SprintUpdateEvent;
import com.phantom.event.impl.entity.player.TickEvent;
import com.phantom.manager.RotationManager;
import com.phantom.modules.impl.movement.VelocityModule;
import com.phantom.util.traits.Util;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.util.PlayerInput;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec2f;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tick events, movement fix and server-side rotation spoofing for the RotationManager. */
@Mixin(value = ClientPlayerEntity.class, priority = Integer.MAX_VALUE)
public class MixinClientPlayerEntity {
    @Shadow
    private float lastPitchClient;
    @Unique
    private float phantom$savedYaw;
    @Unique
    private float phantom$savedPitch;
    @Unique
    private boolean phantom$spoofed;

    @Inject(method = "tick", at = @At("HEAD"))
    private void phantom$preTick(CallbackInfo ci) {
        Util.EVENT_BUS.post(new PreTickEvent());
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void phantom$tick(CallbackInfo ci) {
        Util.EVENT_BUS.post(new TickEvent());
    }

    @Inject(method = "tickMovement", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/input/Input;tick()V", shift = At.Shift.AFTER))
    private void phantom$moveFix(CallbackInfo ci) {
        RotationManager rotation = Phantom.ROTATION_MANAGER;
        if (rotation != null && rotation.isRotating() && rotation.isMoveFixEnabled()) {
            ClientPlayerEntity self = (ClientPlayerEntity) (Object) this;
            PlayerInput real = self.input.playerInput;
            PlayerInput fixed = rotation.computeMoveFixInput(real, self.getYaw());
            if (fixed != real) {
                self.input.playerInput = fixed;
                float leftImpulse = fixed.left() == fixed.right() ? 0.0F : (fixed.left() ? 1.0F : -1.0F);
                float forwardImpulse = fixed.forward() == fixed.backward() ? 0.0F : (fixed.forward() ? 1.0F : -1.0F);
                self.input.movementVector = new Vec2f(leftImpulse, forwardImpulse).normalize();
            }
        }
    }

    // Sprint (Rage): sprint in every direction, set after vanilla's own stop-sprinting checks
    @Inject(method = "tickMovement", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/AbstractClientPlayerEntity;tickMovement()V"))
    private void phantom$sprintUpdate(CallbackInfo ci) {
        Util.EVENT_BUS.post(new SprintUpdateEvent());
    }

    // Sprint (Instant): MoveEvent lets modules rewrite the player's own movement
    @ModifyArg(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/AbstractClientPlayerEntity;move(Lnet/minecraft/entity/MovementType;Lnet/minecraft/util/math/Vec3d;)V"), index = 1)
    private Vec3d phantom$move(MovementType type, Vec3d movement) {
        if (type != MovementType.SELF) return movement;
        MoveEvent event = new MoveEvent(movement);
        Util.EVENT_BUS.post(event);
        return event.getMovement();
    }

    @Inject(method = "sendMovementPackets", at = @At("HEAD"))
    private void phantom$spoofRotationHead(CallbackInfo ci) {
        phantom$spoofed = false;
        RotationManager rm = Phantom.ROTATION_MANAGER;
        if (rm == null) return;
        boolean motion = rm.isRotating();
        boolean silent = rm.isSilentSyncRequired();
        ClientPlayerEntity self = (ClientPlayerEntity) (Object) this;
        // Sprint RageStrict goes through the RotationManager (a MOTION request), so nothing to do here
        if (!motion && !silent) return;

        phantom$savedYaw = self.getYaw();
        phantom$savedPitch = self.getPitch();
        float outYaw = phantom$savedYaw;
        float outPitch = phantom$savedPitch;
        if (motion) {
            outYaw = rm.getRotationYaw();
            outPitch = rm.getRotationPitch();
            rm.setServerDeltaYaw(outYaw - rm.getServerYaw());
            rm.setServerYaw(outYaw);
            rm.setServerPitch(outPitch);
        } else {
            // force a look packet so the server gets our real rotation back after a silent one
            lastPitchClient -= 4.0F;
            float jitter = (float) ((Math.random() * 2.0 - 1.0) * 0.001F);
            outPitch = MathHelper.clamp(outPitch + jitter, -90.0F, 90.0F);
        }
        self.setYaw(outYaw);
        self.setPitch(outPitch);
        phantom$spoofed = true;
    }

    @Inject(method = "sendMovementPackets", at = @At("TAIL"))
    private void phantom$spoofRotationTail(CallbackInfo ci) {
        RotationManager rm = Phantom.ROTATION_MANAGER;
        if (rm == null) return;
        ClientPlayerEntity self = (ClientPlayerEntity) (Object) this;
        if (rm.isRotating()) {
            rm.setServerYaw(self.getYaw());
            rm.setServerPitch(self.getPitch());
        }
        if (phantom$spoofed) {
            self.setYaw(phantom$savedYaw);
            self.setPitch(phantom$savedPitch);
            phantom$spoofed = false;
        }
        rm.setSilentSyncRequired(false);
        rm.resetSilentTick();
    }

    // Velocity (Pagon): the player is not pushed out of blocks he is phased in
    @Inject(method = "pushOutOfBlocks", at = @At("HEAD"), cancellable = true, require = 0)
    private void phantom$cancelBlockPush(double x, double z, CallbackInfo ci) {
        VelocityModule velocity = Phantom.MODULE_MANAGER.getModuleByClass(VelocityModule.class);
        if (velocity != null && velocity.isEnabled() && velocity.block.getValue()) {
            ci.cancel();
        } else if (com.phantom.util.PhaseGuard.active()) {
            // Phase AntiRubberband: standing still in the block, don't let vanilla walk us out of it
            ci.cancel();
        }
    }
}
