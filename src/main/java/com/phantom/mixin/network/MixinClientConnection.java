package com.phantom.mixin.network;

import com.phantom.event.impl.network.PacketEvent;
import com.phantom.util.inventory.InventoryUtil;
import com.phantom.util.traits.Util;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.ClickSlotC2SPacket;
import net.minecraft.network.packet.s2c.play.ScreenHandlerSlotUpdateS2CPacket;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fires PacketEvent.Receive / PacketEvent.Send (cancel the event to drop the packet). */
@Mixin(ClientConnection.class)
public class MixinClientConnection {
    @Shadow
    private Channel channel;
    @Shadow
    @Final
    private NetworkSide side;

    @Inject(method = "channelRead0", at = @At("HEAD"), cancellable = true)
    private void phantom$receive(ChannelHandlerContext context, Packet<?> packet, CallbackInfo ci) {
        if (!channel.isOpen() || packet == null) return;
        try {
            if (phantom$silentSwapFix(packet) || Util.EVENT_BUS.post(new PacketEvent.Receive(packet))) ci.cancel();
        } catch (Exception ignored) {
        }
    }

    /** Drops the server's echo of a hotbar slot we only silently swapped to, so the held item does not flicker. */
    private static boolean phantom$silentSwapFix(Packet<?> packet) {
        if (!(packet instanceof ScreenHandlerSlotUpdateS2CPacket slot) || slot.getSyncId() != 0) return false;
        int index = slot.getSlot();
        if (index < 36 || index > 44) return false;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return false;
        ItemStack packetStack = slot.getStack();
        ItemStack handStack = mc.player.getMainHandStack();
        return !packetStack.isEmpty() && !handStack.isEmpty()
                && ItemStack.areItemsEqual(packetStack, handStack) && packetStack.getCount() == handStack.getCount();
    }

    @Inject(method = "sendImmediately", at = @At("HEAD"), cancellable = true)
    private void phantom$send(Packet<?> packet, ChannelFutureListener callbacks, boolean flush, CallbackInfo ci) {
        if (side != NetworkSide.CLIENTBOUND) return;
        try {
            if (!PacketEvent.isSilent() && Util.EVENT_BUS.post(new PacketEvent.Send(packet))) {
                ci.cancel();
                return;
            }
            if (packet instanceof ClickSlotC2SPacket) InventoryUtil.recordClickPacket();
        } catch (Exception ignored) {
        }
    }

    // only reached when the packet was not cancelled at HEAD
    @Inject(method = "sendImmediately", at = @At("RETURN"))
    private void phantom$sent(Packet<?> packet, ChannelFutureListener callbacks, boolean flush, CallbackInfo ci) {
        if (side != NetworkSide.CLIENTBOUND) return;
        try {
            Util.EVENT_BUS.post(new PacketEvent.Sent(packet));
        } catch (Exception ignored) {
        }
    }
}
