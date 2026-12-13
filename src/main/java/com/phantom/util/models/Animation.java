package com.phantom.util.models;

/** A 0..1 value that moves toward 1 (forward) or 0 over a fixed time, eased or linear. */
public class Animation {
    private final float duration;
    private final boolean eased;
    private float progress;
    private long last = System.currentTimeMillis();

    /** @param duration seconds for a full 0 -> 1 run */
    public Animation(float duration, boolean eased) {
        this.duration = duration;
        this.eased = eased;
    }

    /** Steps toward 1 when forward, else toward 0. */
    public void update(boolean forward) {
        long now = System.currentTimeMillis();
        float step = duration <= 0.0F ? 1.0F : (now - last) / 1000.0F / duration;
        last = now;
        progress = Math.max(0.0F, Math.min(1.0F, progress + (forward ? step : -step)));
    }

    /** Jumps straight to the end state. */
    public void set(boolean forward) {
        progress = forward ? 1.0F : 0.0F;
        last = System.currentTimeMillis();
    }

    public float get() {
        if (!eased) return progress;
        return progress < 0.5F ? 4.0F * progress * progress * progress : 1.0F - (float) Math.pow(-2.0F * progress + 2.0F, 3.0) / 2.0F;
    }
}
