package com.phantom.mixin.christmasgift;

import net.minecraft.client.input.Input;
import net.minecraft.util.math.Vec2f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Allows {@link com.phantom.addon.christmasgift.modules.Disabler} to override protected {@link Input#moveVector}.
 */
@Mixin(Input.class)
public interface ClientInputAccessor {
    @Accessor("movementVector")
    void tridentfly$setMoveVector(Vec2f vec);
}
