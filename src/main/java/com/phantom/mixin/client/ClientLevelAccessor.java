package com.phantom.mixin.client;

import net.minecraft.client.network.PendingUpdateManager;
import net.minecraft.client.world.ClientWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin({ClientWorld.class})
public interface ClientLevelAccessor {
   @Accessor("pendingUpdateManager")
   PendingUpdateManager phantom$getBlockStatePredictionHandler();
}
