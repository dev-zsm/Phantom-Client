package com.phantom.mixin.christmasgift;

import io.netty.channel.ChannelFutureListener;
import net.minecraft.client.MinecraftClient;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.common.CommonPongC2SPacket;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.phantom.addon.christmasgift.modules.TridentFly;
import com.phantom.addon.christmasgift.modules.mace.MaceFlightController;

/**
 * Intercepts wire-level outgoing packets for {@link TridentFly} and {@link MaceFlightController}.
 */
@Mixin(ClientConnection.class)
public class ConnectionMixin {

    @Shadow
    @Final
    private NetworkSide side;

    @Inject(method = "sendImmediately", at = @At("HEAD"), cancellable = true)
    private void tridentfly$onSendPacket(Packet<?> packet, ChannelFutureListener callbacks, boolean flush, CallbackInfo ci) {
        if (this.side != NetworkSide.CLIENTBOUND) return;
        if (TridentFly.onWireSendCheck(packet)) {
            ci.cancel();
        }
    }

    @ModifyVariable(method = "sendImmediately", at = @At("HEAD"), argsOnly = true)
    private Packet<?> tridentfly$replaceSendPacket(Packet<?> packet) {
        if (this.side != NetworkSide.CLIENTBOUND || !MinecraftClient.getInstance().isOnThread()) {
            return packet;
        }
        return TridentFly.replaceSteeringPacket(packet);
    }

    @Inject(method = "sendImmediately", at = @At("RETURN"))
    private void tridentfly$onSendPacketReturn(Packet<?> packet, ChannelFutureListener callbacks, boolean flush, CallbackInfo ci) {
        if (this.side != NetworkSide.CLIENTBOUND) return;
        if (packet instanceof CommonPongC2SPacket) {
            MaceFlightController.onWirePongSent();
        }
        if (MinecraftClient.getInstance().isOnThread()) {
            TridentFly.onWirePacketSent(packet);
        }
    }
}
