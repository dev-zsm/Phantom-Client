package com.phantom.mixin.input;

import com.phantom.event.impl.input.KeyInputEvent;
import com.phantom.util.traits.Util;
import net.minecraft.client.Keyboard;
import net.minecraft.client.input.KeyInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fires KeyInputEvent on key press (1) and release (0). */
@Mixin(Keyboard.class)
public class MixinKeyboard {
    @Inject(method = "onKey", at = @At("HEAD"), cancellable = true)
    private void phantom$onKey(long window, int action, KeyInput input, CallbackInfo ci) {
        if (action == 1) {
            if (Util.EVENT_BUS.post(new KeyInputEvent(input.key(), action))) ci.cancel();
        } else if (action == 0) {
            Util.EVENT_BUS.post(new KeyInputEvent(input.key(), action));
        }
    }
}
