package com.phantom.util.models;

/**
 * Time-based 0..1 animation toward a boolean state (Hachimi / Shoreline style):
 * {@link #setState(boolean)} picks the direction, {@link #getFactor()} returns the eased progress.
 */
public class EasingAnimation {
    public enum Easing { LINEAR, CUBIC_IN_OUT, BACK_OUT }

    private final float durationMs;
    private final Easing easing;
    private boolean state;
    private float progress;
    private long last = System.currentTimeMillis();

    public EasingAnimation(boolean state, float durationMs) {
        this(state, durationMs, Easing.CUBIC_IN_OUT);
    }

    public EasingAnimation(boolean state, float durationMs, Easing easing) {
        this.state = state;
        this.durationMs = durationMs;
        this.easing = easing;
        this.progress = state ? 1.0f : 0.0f;
    }

    public void setState(boolean state) {
        update();
        this.state = state;
    }

    public boolean getState() {
        return state;
    }

    /** Restarts from the opposite end (used to replay the open animation). */
    public void reset() {
        progress = state ? 0.0f : 1.0f;
        last = System.currentTimeMillis();
    }

    public double getFactor() {
        update();
        float t = progress;
        return switch (easing) {
            case LINEAR -> t;
            case CUBIC_IN_OUT -> t < 0.5f ? 4.0f * t * t * t : 1.0f - Math.pow(-2.0f * t + 2.0f, 3.0) / 2.0;
            case BACK_OUT -> {
                double c1 = 1.70158;
                double c3 = c1 + 1.0;
                yield 1.0 + c3 * Math.pow(t - 1.0, 3.0) + c1 * Math.pow(t - 1.0, 2.0);
            }
        };
    }

    private void update() {
        long now = System.currentTimeMillis();
        float step = durationMs <= 0.0f ? 1.0f : (now - last) / durationMs;
        last = now;
        progress = Math.max(0.0f, Math.min(1.0f, progress + (state ? step : -step)));
    }
}
