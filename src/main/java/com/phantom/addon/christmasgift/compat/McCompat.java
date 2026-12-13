package com.phantom.addon.christmasgift.compat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.PositionInterpolator;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;

/**
 * Minecraft 1.21.11 compatibility helpers.
 */
public final class McCompat {
    private McCompat() {}

    public static Packet<?> createSwingPacket(Hand hand) {
        return new HandSwingC2SPacket(hand);
    }

    public static void swingHand(ClientPlayerEntity player, Hand hand, boolean sendPacket) {
        player.swingHand(hand, sendPacket);
    }

    public static Vec3d getInterpolationPosition(PositionInterpolator interp) {
        return interp.getLerpedPos();
    }

    public static Packet<?> createAttackPacket(Entity target, boolean shiftKeyDown) {
        return PlayerInteractEntityC2SPacket.attack(target, shiftKeyDown);
    }

    public static int getEntityMotionId(EntityVelocityUpdateS2CPacket packet) {
        return packet.getEntityId();
    }

    public static boolean hasOpenScreen(MinecraftClient mc) {
        return mc.currentScreen != null;
    }

    public static void swapSlot(ClientPlayerInteractionManager gameMode, int containerId, int slot, int button, PlayerEntity player) {
        gameMode.clickSlot(containerId, slot, button, SlotActionType.SWAP, player);
    }

    public static void pickupSlot(ClientPlayerInteractionManager gameMode, int containerId, int slot, int button, PlayerEntity player) {
        gameMode.clickSlot(containerId, slot, button, SlotActionType.PICKUP, player);
    }
}
