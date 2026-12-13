package com.phantom.util.render;

import com.phantom.util.traits.Util;
import net.minecraft.client.network.OtherClientPlayerEntity;
import net.minecraft.entity.player.PlayerEntity;

/** Frozen copies of players (not added to the world) for pop chams and logout spots. */
public final class Ghosts implements Util {
    private Ghosts() {
    }

    public static OtherClientPlayerEntity copy(PlayerEntity player) {
        OtherClientPlayerEntity ghost = new OtherClientPlayerEntity(mc.world, player.getGameProfile());
        ghost.copyPositionAndRotation(player);
        ghost.lastX = ghost.getX();
        ghost.lastY = ghost.getY();
        ghost.lastZ = ghost.getZ();
        ghost.bodyYaw = ghost.lastBodyYaw = player.bodyYaw;
        ghost.headYaw = ghost.lastHeadYaw = player.headYaw;
        ghost.setPose(player.getPose());
        ghost.setSneaking(player.isSneaking());
        ghost.deathTime = 0;
        ghost.hurtTime = 0;
        return ghost;
    }

    /** Moves a ghost (and its interpolation start, so it does not slide) to a new position. */
    public static void moveTo(OtherClientPlayerEntity ghost, double x, double y, double z) {
        ghost.setPosition(x, y, z);
        ghost.lastX = x;
        ghost.lastY = y;
        ghost.lastZ = z;
    }
}
