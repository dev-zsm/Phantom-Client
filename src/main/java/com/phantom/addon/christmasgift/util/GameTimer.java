package com.phantom.addon.christmasgift.util;

/**
 * Client game speed override (Meteor's Timer module, which Phantom does not have). Disabler slows the game down to
 * this speed ahead of unloaded chunks; MixinChristmasTimer applies it to the render tick counter.
 */
public final class GameTimer {
    public static final double OFF = 1.0;
    private static volatile double multiplier = OFF;

    private GameTimer() {
    }

    public static void set(double value) {
        multiplier = value;
    }

    public static void reset() {
        multiplier = OFF;
    }

    public static float multiplier() {
        return (float) multiplier;
    }
}
