package com.phantom.mixin.network;

import com.phantom.Phantom;
import com.phantom.modules.impl.combat.AutoSwordModule;
import com.phantom.modules.impl.misc.NoRotateModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** On a server setback: tell AutoSword, and keep our camera rotation if a silent rotation caused it. */
@Mixin(ClientPlayNetworkHandler.class)
public class MixinClientPlayNetworkHandler {
    @Unique
    private float phantom$prevYaw;
    @Unique
    private float phantom$prevPitch;

    @Inject(method = "onPlayerPositionLook", at = @At("HEAD"))
    private void phantom$setbackHead(PlayerPositionLookS2CPacket packet, CallbackInfo ci) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || Phantom.MODULE_MANAGER == null) return;
        // NoRotate: keep our own yaw / pitch (only on the main thread pass, with the current rotation)
        if (mc.isOnThread() && NoRotateModule.INSTANCE != null) NoRotateModule.INSTANCE.editTeleport(packet);
        AutoSwordModule sword = Phantom.MODULE_MANAGER.getModuleByClass(AutoSwordModule.class);
        if (sword != null) sword.onServerSetback();
        phantom$prevYaw = mc.player.getYaw();
        phantom$prevPitch = mc.player.getPitch();
    }

    @Inject(method = "onPlayerPositionLook", at = @At("TAIL"))
    private void phantom$setbackTail(PlayerPositionLookS2CPacket packet, CallbackInfo ci) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null && Phantom.ROTATION_MANAGER != null && Phantom.ROTATION_MANAGER.isSilentActive()) {
            mc.player.setYaw(phantom$prevYaw);
            mc.player.setPitch(phantom$prevPitch);
        }
    }
}
