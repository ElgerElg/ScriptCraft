#version 150
uniform sampler2D Sampler0;
uniform vec3 Frame;    // pass, elapsed seconds, lightning
uniform vec4 Effects;  // blur, grain, glitch, ambient
uniform vec4 Motion;   // shake, sway, pulse, wave
uniform vec4 Vignette;
uniform vec4 LightTint;
uniform vec4 Tint;
in vec2 uv;
out vec4 fragColor;

float hash(vec2 p) {
    vec3 v = fract(p.xyx * vec3(0.1031, 0.1030, 0.0973));
    v += dot(v, v.yzx + 33.33);
    return fract((v.x + v.y) * v.z);
}

vec3 blur(vec2 pos, vec2 axis, float sigma) {
    vec3 sum = texture(Sampler0, pos).rgb;
    if (sigma < 0.25) return sum;
    float total = 1.0;
    int radius = int(ceil(2.5 * sigma));
    for (int i = 1; i <= radius; ++i) {
        float d = float(i) / sigma;
        float weight = exp(-0.5 * d * d);
        vec2 offset = axis * float(i);
        sum += weight * (texture(Sampler0, pos + offset).rgb + texture(Sampler0, pos - offset).rgb);
        total += 2.0 * weight;
    }
    return sum / total;
}

vec2 animate(vec2 p, float t) {
    float zoom = 0.018 * Motion.x + 0.035 * Motion.y + 0.024 * Motion.w
               + 0.045 * Motion.z * (1.0 - cos(3.6 * t));
    p = (p - 0.5) / (1.0 + zoom) + 0.5;
    p += Motion.x * 0.004 * (sin(t * vec2(72.0, 91.0)) + sin(t * vec2(119.0, 57.0)));
    p += Motion.y * vec2(0.016 * sin(1.6 * t), 0.009 * sin(2.3 * t));
    p += Motion.w * 0.009 * sin(p.yx * vec2(19.0, 13.0) + t * vec2(3.0, -2.0));
    return p;
}

void main() {
    float edge = smoothstep(0.28, 1.42, length(uv * 2.0 - 1.0));
    if (Frame.x > 1.5) {
        fragColor = vec4(Vignette.rgb, edge * Vignette.a);
        return;
    }
    vec2 size = vec2(textureSize(Sampler0, 0));
    float sigma = Effects.x * clamp(size.y / 155.0, 4.0, 10.0);
    if (Frame.x < 0.5) {
        fragColor = vec4(blur(uv, vec2(1.0 / size.x, 0.0), sigma), 1.0);
        return;
    }

    float t = Frame.y;
    vec2 pos = animate(uv, t);
    float tick = floor(t * 17.0);
    float band = floor(pos.y * 48.0 + hash(vec2(tick, 7.0)));
    float tear = step(0.98 - 0.31 * Effects.z, hash(vec2(band, tick))) * Effects.z;
    pos.x += tear * (hash(vec2(tick, band)) - 0.5) * 0.17;
    vec2 axis = vec2(0.0, 1.0 / size.y);
    vec3 color = blur(pos, axis, sigma);
    if (Effects.z > 0.004) {
        vec2 split = vec2(0.003 * Effects.z + 0.012 * tear, 0.0);
        color.r = blur(pos + split, axis, sigma).r;
        color.b = blur(pos - split, axis, sigma).b;
        color *= 1.0 - tear * 0.15 * step(0.5, fract(gl_FragCoord.y / 3.0));
    }

    // Multiplicative light keeps blacks black and white light neutral.
    color *= mix(vec3(1.0), LightTint.rgb, 0.78 * LightTint.a);
    color *= mix(0.43, 1.0, Effects.w);
    color = mix(color, vec3(0.91, 0.95, 1.0), Frame.z * 0.65);
    color = mix(color, Tint.rgb, Tint.a * 0.65);
    color = mix(color, Vignette.rgb, edge * Vignette.a);
    float noise = hash(gl_FragCoord.xy + mod(floor(t * 30.0), 1024.0)) - 0.5;
    color += noise * Effects.y * 0.32;
    fragColor = vec4(color, 1.0);
}
