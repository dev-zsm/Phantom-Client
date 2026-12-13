package com.phantom.mixin.network;

import net.minecraft.entity.EntityPosition;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Rewrite the position / rotation a server teleport sets (used by NoRotate). */
@Mixin(PlayerPositionLookS2CPacket.class)
public interface PlayerPositionLookAccessor {
    @Mutable
    @Accessor("change")
    void phantom$setChange(EntityPosition change);
}
