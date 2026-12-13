package com.phantom.mixin.input;

import com.phantom.event.impl.input.MouseInputEvent;
import com.phantom.util.traits.Util;
import net.minecraft.client.Mouse;
import net.minecraft.client.input.MouseInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fires MouseInputEvent on mouse button press / release. */
@Mixin(Mouse.class)
public class MixinMouse {
    @Inject(method = "onMouseButton", at = @At("HEAD"), cancellable = true)
    private void phantom$onMouseButton(long window, MouseInput input, int action, CallbackInfo ci) {
        if (Util.EVENT_BUS.post(new MouseInputEvent(input.button(), action))) ci.cancel();
    }
}
