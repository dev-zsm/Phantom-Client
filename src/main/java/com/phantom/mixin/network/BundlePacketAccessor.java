package com.phantom.mixin.network;

import net.minecraft.network.packet.BundlePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Replace the packets of a bundle (used by VelocityModule to drop the knockback inside bundles). */
@Mixin(BundlePacket.class)
public interface BundlePacketAccessor {
    @Mutable
    @Accessor("packets")
    void phantom$setPackets(Iterable<?> packets);
}
