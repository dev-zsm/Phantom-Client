package com.phantom.modules.impl.render;

/** Animation curves (Hachimi Easing). */
public enum Easing {
    LINEAR, IN_SINE, OUT_SINE, IN_OUT_SINE, IN_QUAD, OUT_QUAD, IN_OUT_QUAD, IN_CUBIC, OUT_CUBIC, IN_OUT_CUBIC,
    IN_EXPO, OUT_EXPO, IN_BACK, OUT_BACK, OUT_ELASTIC, OUT_BOUNCE;

    public float apply(float t) {
        t = Math.max(0.0F, Math.min(1.0F, t));
        return switch (this) {
            case LINEAR -> t;
            case IN_SINE -> (float) (1.0 - Math.cos(t * Math.PI / 2.0));
            case OUT_SINE -> (float) Math.sin(t * Math.PI / 2.0);
            case IN_OUT_SINE -> (float) (-(Math.cos(Math.PI * t) - 1.0) / 2.0);
            case IN_QUAD -> t * t;
            case OUT_QUAD -> 1.0F - (1.0F - t) * (1.0F - t);
            case IN_OUT_QUAD -> t < 0.5F ? 2.0F * t * t : 1.0F - (float) Math.pow(-2.0 * t + 2.0, 2.0) / 2.0F;
            case IN_CUBIC -> t * t * t;
            case OUT_CUBIC -> 1.0F - (float) Math.pow(1.0 - t, 3.0);
            case IN_OUT_CUBIC -> t < 0.5F ? 4.0F * t * t * t : 1.0F - (float) Math.pow(-2.0 * t + 2.0, 3.0) / 2.0F;
            case IN_EXPO -> t == 0.0F ? 0.0F : (float) Math.pow(2.0, 10.0 * t - 10.0);
            case OUT_EXPO -> t == 1.0F ? 1.0F : 1.0F - (float) Math.pow(2.0, -10.0 * t);
            case IN_BACK -> 2.70158F * t * t * t - 1.70158F * t * t;
            case OUT_BACK -> 1.0F + 2.70158F * (float) Math.pow(t - 1.0, 3.0) + 1.70158F * (float) Math.pow(t - 1.0, 2.0);
            case OUT_ELASTIC -> t == 0.0F || t == 1.0F ? t
                    : (float) (Math.pow(2.0, -10.0 * t) * Math.sin((t * 10.0 - 0.75) * (2.0 * Math.PI / 3.0)) + 1.0);
            case OUT_BOUNCE -> bounce(t);
        };
    }

    private static float bounce(float t) {
        float n = 7.5625F, d = 2.75F;
        if (t < 1.0F / d) return n * t * t;
        if (t < 2.0F / d) return n * (t -= 1.5F / d) * t + 0.75F;
        if (t < 2.5F / d) return n * (t -= 2.25F / d) * t + 0.9375F;
        return n * (t -= 2.625F / d) * t + 0.984375F;
    }
}
