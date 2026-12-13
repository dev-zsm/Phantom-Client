package com.phantom.mixin.network;

import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read / rewrite the velocity of a knockback packet (used by VelocityModule). */
@Mixin(EntityVelocityUpdateS2CPacket.class)
public interface EntityVelocityUpdateAccessor {
    @Accessor("entityId")
    int phantom$getId();

    @Accessor("velocity")
    Vec3d phantom$getVelocity();

    @Mutable
    @Accessor("velocity")
    void phantom$setVelocity(Vec3d velocity);
}
