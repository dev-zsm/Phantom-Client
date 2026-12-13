package com.phantom.mixin.christmasgift;

import net.minecraft.client.network.PendingUpdateManager;
import net.minecraft.client.world.ClientWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Exposes package-private {@link ClientWorld#getPendingUpdateManager()} for prediction sequence IDs.
 */
@Mixin(ClientWorld.class)
public interface ClientLevelAccessor {
    @Invoker("getPendingUpdateManager")
    PendingUpdateManager tridentfly$getBlockStatePredictionHandler();
}
