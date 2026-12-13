package com.phantom.mixin.network;

import com.phantom.Phantom;
import com.phantom.event.Stage;
import com.phantom.event.impl.network.AttackBlockEvent;
import com.phantom.event.impl.network.AttackEntityEvent;
import com.phantom.modules.impl.combat.OffhandModule;
import com.phantom.util.traits.Util;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientPlayerInteractionManager.class)
public class MixinClientPlayerInteractionManager {
    @Unique
    private float phantom$origUseYaw;
    @Unique
    private float phantom$origUsePitch;
    @Unique
    private boolean phantom$useSpoofed;

    @Inject(method = "interactItem", at = @At("HEAD"), cancellable = true)
    private void phantom$interactItemHead(PlayerEntity player, Hand hand, CallbackInfoReturnable<ActionResult> cir) {
        phantom$useSpoofed = false;
        if (player != MinecraftClient.getInstance().player || Phantom.MODULE_MANAGER == null) return;

        // Offhand: don't throw the offhand pearl while it is only there for eating
        if (hand == Hand.OFF_HAND && player.getStackInHand(hand).isOf(Items.ENDER_PEARL)) {
            OffhandModule offhand = Phantom.MODULE_MANAGER.getModuleByClass(OffhandModule.class);
            if (offhand != null && offhand.shouldBlockOffhandPearl()) {
                cir.setReturnValue(ActionResult.PASS);
                return;
            }
        }

        // items are used toward the spoofed rotation
        if (Phantom.ROTATION_MANAGER.isRotating() && !Phantom.ROTATION_MANAGER.isBypassUseSpoof()) {
            phantom$origUseYaw = player.getYaw();
            phantom$origUsePitch = player.getPitch();
            player.setYaw(Phantom.ROTATION_MANAGER.getRotationYaw());
            player.setPitch(Phantom.ROTATION_MANAGER.getRotationPitch());
            phantom$useSpoofed = true;
        }
    }

    @Inject(method = "interactItem", at = @At("RETURN"))
    private void phantom$interactItemReturn(PlayerEntity player, Hand hand, CallbackInfoReturnable<ActionResult> cir) {
        if (!phantom$useSpoofed) return;
        phantom$useSpoofed = false;
        player.setYaw(phantom$origUseYaw);
        player.setPitch(phantom$origUsePitch);
    }

    @Inject(method = "attackEntity", at = @At("HEAD"))
    private void phantom$attackEntityPre(PlayerEntity player, Entity target, CallbackInfo ci) {
        Util.EVENT_BUS.post(new AttackEntityEvent(target, Stage.PRE));
    }

    @Inject(method = "attackEntity", at = @At("RETURN"))
    private void phantom$attackEntityPost(PlayerEntity player, Entity target, CallbackInfo ci) {
        Util.EVENT_BUS.post(new AttackEntityEvent(target, Stage.POST));
    }

    @Inject(method = "attackBlock", at = @At("HEAD"), cancellable = true)
    private void phantom$attackBlock(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null || mc.player == null) return;
        if (Util.EVENT_BUS.post(new AttackBlockEvent(pos, mc.world.getBlockState(pos), direction))) cir.setReturnValue(false);
    }
}
