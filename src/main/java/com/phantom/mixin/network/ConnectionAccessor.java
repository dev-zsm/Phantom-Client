package com.phantom.mixin.network;

import io.netty.channel.Channel;
import net.minecraft.network.ClientConnection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin({ClientConnection.class})
public interface ConnectionAccessor {
   @Accessor("channel")
   Channel getChannel();
}
