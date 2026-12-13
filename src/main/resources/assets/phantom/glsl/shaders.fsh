#version 330 core
// Phantom Shaders: silhouettes (mask: entity color, alpha 1) -> outline / fill / glow / dots / image.
in vec2 uv;
out vec4 fragColor;

uniform sampler2D uMask;
uniform sampler2D uImage;
uniform vec2 resolution;
uniform int outlineOn;
uniform float radius;
uniform int fastOutline;
uniform int samples;
uniform int steps;
uniform int glow;
uniform int inner;
uniform float glowRadius;
uniform float time;
uniform int mode;
uniform int syncColor;
uniform int dots;
uniform float dotRadius;
uniform vec4 color2;
uniform float factor;
uniform float saturation;
uniform float brightness;
uniform int image;
uniform int mixColor;
uniform float mixFactor;
uniform float opacity;

vec3 hsv2rgb(vec3 c) {
    vec4 K = vec4(1.0, 2.0 / 3.0, 1.0 / 3.0, 3.0);
    vec3 p = abs(fract(c.xxx + K.xyz) * 6.0 - K.www);
    return c.z * mix(K.xxx, clamp(p - K.xxx, 0.0, 1.0), c.y);
}

vec3 fillColor(vec3 base, vec2 p) {
    if (mode == 1) {
        float t = 0.5 + 0.5 * sin(time + (p.x + p.y) * factor * 6.2831853);
        return mix(base, color2.rgb, t);
    }
    if (mode == 2) {
        float h = fract(time * 0.1 + (p.x + p.y) * factor * 0.5);
        return hsv2rgb(vec3(h, saturation, brightness));
    }
    return base;
}

// nearest pixel matching `wantInside` within `reach` pixels: x = distance (1e9 if none), the color in hit
float search(bool wantInside, float reach, out vec4 hit) {
    vec2 texel = 1.0 / resolution;
    float best = 1e9;
    hit = vec4(0.0);
    if (fastOutline == 1) {
        int dirs = max(samples, 4);
        int st = max(steps, 1);
        for (int i = 0; i < 64; i++) {
            if (i >= dirs) break;
            float ang = 6.2831853 * float(i) / float(dirs);
            vec2 dir = vec2(cos(ang), sin(ang));
            for (int s = 1; s <= 32; s++) {
                if (s > st) break;
                float d = reach * float(s) / float(st);
                if (d >= best) break;
                vec4 c = texture(uMask, uv + dir * d * texel);
                if ((c.a > 0.5) == wantInside) { best = d; hit = c; break; }
            }
        }
    } else {
        int r = int(min(ceil(reach), 8.0));
        for (int x = -8; x <= 8; x++) {
            if (abs(x) > r) continue;
            for (int y = -8; y <= 8; y++) {
                if (abs(y) > r) continue;
                float d = length(vec2(x, y));
                if (d > reach || d >= best || (x == 0 && y == 0)) continue;
                vec4 c = texture(uMask, uv + vec2(x, y) * texel);
                if ((c.a > 0.5) == wantInside) { best = d; hit = c; }
            }
        }
    }
    return best;
}

void main() {
    vec4 m = texture(uMask, uv);
    float reach = glow == 1 ? radius * (1.0 + glowRadius * 3.0) : radius;
    if (m.a > 0.5) {
        vec3 col = fillColor(m.rgb, uv);
        float a = opacity;
        if (image == 1) {
            vec3 img = texture(uImage, uv).rgb;
            col = mixColor == 1 ? mix(col, img, mixFactor) : img;
        }
        if (dots == 1) {
            vec2 cell = mod(gl_FragCoord.xy, max(dotRadius, 2.0));
            a = (cell.x < 1.5 && cell.y < 1.5) ? 1.0 : 0.0;
        }
        if (outlineOn == 1 && glow == 1 && inner == 1) {
            vec4 outside;
            float d = search(false, reach, outside);
            if (d < 1e8) a = max(a, pow(1.0 - d / reach, 2.0));
        }
        fragColor = vec4(col, a);
        return;
    }
    if (outlineOn == 0) discard;
    vec4 hit;
    float d = search(true, reach, hit);
    if (d > reach) discard;
    vec3 col = syncColor == 1 ? fillColor(hit.rgb, uv) : hit.rgb;
    float a = glow == 1 ? pow(1.0 - d / reach, 1.6) : 1.0;
    fragColor = vec4(col, a);
}