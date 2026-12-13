#version 330 core
// Phantom Chams bloom: blurred glow of the chams shapes drawn in the mask.
in vec2 uv;
out vec4 fragColor;

uniform sampler2D uMask;
uniform vec2 resolution;
uniform int levels;
uniform float offset;
uniform float intensity;

void main() {
    vec2 texel = 1.0 / resolution;
    vec4 sum = vec4(0.0);
    float weights = 0.0;
    for (int l = 1; l <= 5; l++) {
        if (l > levels) break;
        float d = offset * float(l);
        float w = 1.0 / float(l);
        for (int i = 0; i < 12; i++) {
            float ang = 6.2831853 * (float(i) + 0.5 * float(l)) / 12.0;
            vec4 s = texture(uMask, uv + vec2(cos(ang), sin(ang)) * d * texel);
            sum += vec4(s.rgb * s.a, s.a) * w;
            weights += w;
        }
    }
    vec4 c = sum / max(weights, 0.0001);
    if (c.a <= 0.001) discard;
    fragColor = vec4(c.rgb / c.a, clamp(c.a * intensity, 0.0, 1.0));
}