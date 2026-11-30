#include <metal_stdlib>
#include <SwiftUI/SwiftUI_Metal.h>
using namespace metal;

static float hash21(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

static float valueNoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + float2(1.0, 0.0));
    float c = hash21(i + float2(0.0, 1.0));
    float d = hash21(i + float2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

[[ stitchable ]] half4 trajectoryAura(
    float2 position,
    SwiftUI::Layer layer,
    float time,
    half4 accent
) {
    half4 base = layer.sample(position);

    const float2 dirs[8] = {
        float2(1.0, 0.0), float2(-1.0, 0.0),
        float2(0.0, 1.0), float2(0.0, -1.0),
        float2(0.707, 0.707), float2(-0.707, 0.707),
        float2(0.707, -0.707), float2(-0.707, -0.707)
    };

    half4 nearRing = half4(0.0);
    half4 farRing = half4(0.0);
    for (int i = 0; i < 8; i++) {
        nearRing += layer.sample(position + dirs[i] * 3.5);
        farRing += layer.sample(position + dirs[i] * 7.5);
    }
    nearRing *= 0.125h;
    farRing *= 0.125h;

    half pulse = half(0.78 + 0.22 * sin(time * 3.4));
    half auraAlpha = (nearRing.a * 0.45h + farRing.a * 0.26h) * pulse * (1.0h - base.a * 0.65h);
    half3 auraRgb = accent.rgb * auraAlpha;

    return half4(base.rgb + auraRgb, max(base.a, auraAlpha));
}

[[ stitchable ]] half4 arrivalPulseRing(
    float2 position,
    half4 currentColor,
    float time,
    float2 size,
    half4 ringColor
) {
    float2 center = size * 0.5;
    float maxR = max(1.0, min(size.x, size.y) * 0.48);
    float dist = length(position - center) / maxR;

    float phase1 = fract(time * 0.65);
    float phase2 = fract(time * 0.65 + 0.5);

    float w1 = smoothstep(0.11, 0.0, abs(dist - phase1)) * (1.0 - phase1);
    float w2 = smoothstep(0.11, 0.0, abs(dist - phase2)) * (1.0 - phase2);
    float halo = smoothstep(0.55, 0.12, dist) * 0.18;

    half alpha = clamp(half(w1 * 0.65 + w2 * 0.45 + halo), 0.0h, 0.85h);
    return half4(ringColor.rgb * alpha, alpha);
}

[[ stitchable ]] half4 liquidBadgeSheen(
    float2 position,
    half4 currentColor,
    float time,
    float2 size
) {
    if (currentColor.a <= 0.01h) {
        return currentColor;
    }
    float2 uv = position / max(size, float2(1.0));
    float sweep = fract(time * 0.42) * 2.2 - 0.6;
    float diag = uv.x * 0.85 + uv.y * 0.35;
    float band = smoothstep(0.22, 0.0, abs(diag - sweep));
    half3 highlighted = clamp(currentColor.rgb + half3(band * 0.28h) * currentColor.a, 0.0h, 1.0h);
    return half4(highlighted, currentColor.a);
}

[[ stitchable ]] half4 holographicFoil(
    float2 position,
    half4 currentColor,
    float2 size,
    float2 tilt,
    float time,
    half4 primaryTint,
    half4 secondaryTint
) {
    if (currentColor.a <= 0.01h) {
        return currentColor;
    }
    float2 uv = position / max(size, float2(1.0));
    float angleShift = uv.x * 1.45 + uv.y * 0.95 + tilt.x * 1.85 + tilt.y * 1.35 + time * 0.14;

    half3 spectrum;
    spectrum.r = half(0.5 + 0.5 * cos(6.28318 * (angleShift + 0.00)));
    spectrum.g = half(0.5 + 0.5 * cos(6.28318 * (angleShift + 0.33)));
    spectrum.b = half(0.5 + 0.5 * cos(6.28318 * (angleShift + 0.67)));

    half personaMix = half(clamp(uv.x * 0.7 + uv.y * 0.3 + tilt.x * 0.25, 0.0, 1.0));
    half3 personaWash = mix(primaryTint.rgb, secondaryTint.rgb, personaMix);
    half3 blendedSpectrum = mix(spectrum, personaWash, 0.44h);

    float2 glareCenter = float2(0.5 + tilt.x * 0.38, 0.5 + tilt.y * 0.38);
    float d = length((uv - glareCenter) * float2(1.0, 0.72));
    float spec = smoothstep(0.52, 0.0, d);

    float edgeX = min(uv.x, 1.0 - uv.x);
    float edgeY = min(uv.y, 1.0 - uv.y);
    float rim = smoothstep(0.14, 0.0, min(edgeX, edgeY));

    half foilStrength = half(0.08 + spec * 0.13 + rim * 0.17);
    half3 lit = mix(currentColor.rgb, currentColor.rgb * 0.78h + blendedSpectrum * 0.42h, foilStrength);
    lit += half3(spec * 0.14h * currentColor.a);

    return half4(clamp(lit, 0.0h, 1.0h), currentColor.a);
}

[[ stitchable ]] half4 auroraCurtain(
    float2 position,
    half4 currentColor,
    float2 size,
    float time,
    half4 accent
) {
    float2 uv = position / max(size, float2(1.0));
    float wave1 = sin(uv.x * 4.5 + time * 1.15) * 0.16 + 0.48;
    float wave2 = cos(uv.x * 3.1 - time * 0.85 + 1.4) * 0.18 + 0.54;
    float n = valueNoise(uv * float2(4.0, 3.0) + float2(time * 0.28, -time * 0.18));

    float ribbon1 = exp(-abs(uv.y - wave1 + (n - 0.5) * 0.18) * 7.5);
    float ribbon2 = exp(-abs(uv.y - wave2 + (n - 0.5) * 0.15) * 6.5);

    half3 sand = half3(0.84h, 0.66h, 0.49h);
    half3 sage = half3(0.49h, 0.65h, 0.58h);
    half3 col = accent.rgb * half(ribbon1 * 0.68) + mix(sand, sage, half(uv.x)) * half(ribbon2 * 0.56);
    half alpha = clamp(half(ribbon1 * 0.28 + ribbon2 * 0.22 + 0.05), 0.0h, 0.36h);

    return half4(clamp(col * alpha, 0.0h, 1.0h), alpha);
}
