package com.phantom.mixin.christmasgift;

import net.minecraft.network.NetworkSide;
import net.minecraft.network.listener.PacketListener;
import net.minecraft.network.packet.Packet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.phantom.addon.christmasgift.modules.Disabler;
import com.phantom.addon.christmasgift.modules.MaceKill;

/**
 * Notifies {@link Disabler} and {@link MaceKill} right after incoming clientbound packets update world state.
 */
@Mixin(targets = "net.minecraft.network.PacketApplyBatcher$Entry")
public class PacketProcessorMixin {

    @Shadow
    @Final
    private PacketListener listener;

    @Shadow
    @Final
    private Packet<?> packet;

    @Inject(
            method = "apply",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/network/packet/Packet;apply(Lnet/minecraft/network/listener/PacketListener;)V",
                    shift = At.Shift.AFTER
            )
    )
    private void tridentfly$afterApply(CallbackInfo ci) {
        if (listener.getSide() == NetworkSide.CLIENTBOUND) {
            Disabler.onPacketReceivePostStatic(packet);
            MaceKill.onPacketReceivePostStatic(packet);
        }
    }
}
