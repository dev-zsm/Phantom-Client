package com.phantom.mixin.christmasgift;

import net.minecraft.client.network.ClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Exposes last-sent packet position and rotation fields on {@link ClientPlayerEntity}.
 */
@Mixin(ClientPlayerEntity.class)
public interface EntityRotationAccessor {
    @Accessor("lastXClient")
    void tridentfly$setXLast(double value);

    @Accessor("lastYClient")
    void tridentfly$setYLast(double value);

    @Accessor("lastZClient")
    void tridentfly$setZLast(double value);

    @Accessor("lastYawClient")
    float tridentfly$getYRotLast();

    @Accessor("lastYawClient")
    void tridentfly$setYRotLast(float value);

    @Accessor("lastPitchClient")
    void tridentfly$setXRotLast(float value);

    @Accessor("lastOnGround")
    void tridentfly$setLastOnGround(boolean value);

    @Accessor("ticksSinceLastPositionPacketSent")
    void tridentfly$setPositionReminder(int value);
}
