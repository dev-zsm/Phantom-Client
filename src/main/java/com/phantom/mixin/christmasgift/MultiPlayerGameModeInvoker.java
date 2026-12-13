package com.phantom.mixin.christmasgift;

import net.minecraft.client.network.ClientPlayerInteractionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Invoker interface for syncing the selected hotbar slot via {@link ClientPlayerInteractionManager#syncSelectedSlot()}.
 */
@Mixin(ClientPlayerInteractionManager.class)
public interface MultiPlayerGameModeInvoker {

    @Invoker("syncSelectedSlot")
    void christmasgift$ensureHasSentCarriedItem();
}
