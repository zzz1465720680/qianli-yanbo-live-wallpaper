package com.qianli.wallpaper.gl

object ShaderSources {

    const val SCENE_VERTEX = """#version 300 es
layout(location = 0) in vec2 aPos;
out vec2 vUv;
void main() {
    vUv = aPos * 0.5 + 0.5;
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

    /**
     * Single-pass TBDR-friendly OpenGL ES 3.00 fragment shader for
     * 《千里烟波 · 青绿水墨长卷》 (Dedicated 2-Screen Twin Scroll + 4D Living Engine).
     *
     * Portrait framing and hit tests share a crop. Sun and moon sit below the clock.
     */
    const val SCENE_FRAGMENT = """#version 300 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uFarTex;
uniform sampler2D uMidTex;
uniform sampler2D uNearTex;
uniform sampler2D uMaskEnvTex;
uniform sampler2D uMaskEmissiveTex;
uniform sampler2D uNoiseTex;

uniform vec2  uResolution;       // viewport px (e.g. 1220, 2712)
uniform vec2  uMidAspect;        // (midAspect, farAspect) e.g. (2960/2712, 1800/2712)
uniform float uTime;             // elapsed seconds
uniform float uScrollPos;        // 0.0 = Page 1 (Left), 0.5 = Lock Center, 1.0 = Page 2 (Right)
uniform float uUnlockProgress;   // 0.0 = Lock Screen, 1.0 = Home Screen
uniform vec4  uMidCrop;          // centre.xy, span.zw from PortraitMotion
uniform vec2  uGyro;             // smoothed (-1..1, -1..1)

// 4D environment uniforms
uniform float uPigment;          // material strength only; never a screen-wide filter
uniform float uDayArc;           // sunrise..sunset from the selected city, clamped
uniform float uSolarElev;        // -1.0 (midnight) .. 0.0 (horizon) .. +1.0 (noon)
uniform float uDawnDusk;         // 0.0..1.0 peak around sunrise/sunset
uniform float uNightFactor;      // 0.0 (day) .. 1.0 (deep night)
uniform float uMoonLevel;        // 0 = original ink, 1 = moonlit, 1.67 = luminous
uniform float uQuiet;            // actual bedtime, independent of the studio's clock
uniform float uSeasonPhase;      // 0.0=Spring, 1.0=Summer, 2.0=Autumn, 3.0=Winter (cyclic 0..4)
uniform float uTempNorm;         // 0.0 (-5C cold) .. 0.5 (16C mild) .. 1.0 (38C hot)

// Weather weights (smoothly blended 0..1)
uniform float uCloudCover;       // 0..1
uniform float uFogWeight;        // WMO-reported fog only
uniform float uValleyMist;       // 0..1 inferred moisture, never a replacement weather code
uniform float uRainWeight;       // 0..1
uniform float uThunderWeight;    // 0..1
uniform float uSnowWeight;       // 0..1
uniform float uWindSpeed;        // normalized 0.1..2.0
uniform float uLightning;        // transient sheet-lightning flash 0..1

// Interaction & readability
uniform float uHomeScrim;        // 0.0..0.35 applied smoothly on Home icon zone
uniform vec4  uRipples[6];       // (midU, midV, ageSec, strength)

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

vec2 sampleNoise(vec2 uv) {
    return texture(uNoiseTex, uv).rg;
}

float seasonWeight(float phase, float center) {
    float d = abs(phase - center);
    d = min(d, 4.0 - d);
    return (1.0 - smoothstep(0.15, 1.15, d));
}

// Work on the existing paint, before weather/light, not a final-frame saturation filter.
// Paper, white water and the dark outlines do not receive the mineral glaze. The two
// colour axes follow the original blue rims, green washes and lower ochre strata.
vec3 rockPigment(vec3 c, float stone, float grain) {
    float y = dot(c, vec3(0.24, 0.67, 0.09));
    float body = smoothstep(0.17, 0.45, y) * (1.0 - smoothstep(0.68, 0.886, y));
    float cool = smoothstep(-0.043, 0.051, c.g - c.r + 0.12 * (c.b - c.r));
    float blue = smoothstep(-0.087, 0.018, c.b - c.g);
    float warm = smoothstep(0.036, 0.138, c.r - c.g);
    float glaze = body * stone * (0.97 + grain * 0.18);
    vec3 greenPigment = vec3(-0.235, 0.029, -0.063);
    vec3 bluePigment  = vec3(-0.254,-0.033,  0.138);
    vec3 colour = mix(greenPigment, bluePigment, blue);
    vec3 ochre = vec3(0.085, -0.014, -0.093);
    c += (colour * cool + ochre * warm) * glaze;
    c += (grain * 0.036 + (y - 0.54) * 0.105) * glaze;
    return max(c, vec3(0.018));
}

void evalSkyPalette(out vec3 zenith, out vec3 midSky, out vec3 horizon, out vec3 sunColor) {
    vec3 dayZenith  = vec3(0.462, 0.689, 0.778);
    vec3 dayMid     = vec3(0.817, 0.881, 0.844);
    vec3 dayHorizon = vec3(0.990, 0.903, 0.735);

    vec3 duskZenith  = vec3(0.216, 0.346, 0.505);
    vec3 duskMid     = vec3(0.874, 0.624, 0.443);
    vec3 duskHorizon = vec3(1.0, 0.738, 0.432);

    vec3 nightZenith  = vec3(0.032, 0.064, 0.115);
    vec3 nightMid     = vec3(0.124, 0.215, 0.29);
    vec3 nightHorizon = vec3(0.23, 0.34, 0.41);

    float nf = clamp(uNightFactor, 0.0, 1.0);
    float dd = clamp(uDawnDusk, 0.0, 1.0);

    zenith  = mix(dayZenith,  nightZenith,  nf);
    midSky  = mix(dayMid,     nightMid,     nf);
    horizon = mix(dayHorizon, nightHorizon, nf);

    zenith  = mix(zenith,  duskZenith,  dd * 0.78);
    midSky  = mix(midSky,  duskMid,     dd * 0.82);
    horizon = mix(horizon, duskHorizon, dd * 0.88);

    float cold = (1.0 - smoothstep(0.0, 0.38, uTempNorm));
    float warm = smoothstep(0.62, 1.0, uTempNorm);
    vec3 coldBias = vec3(0.91, 0.96, 1.06);
    vec3 warmBias = vec3(1.06, 1.01, 0.93);
    vec3 tempMult = mix(vec3(1.0), coldBias, cold * 0.65);
    tempMult = mix(tempMult, warmBias, warm * 0.55);
    zenith  *= tempMult;
    midSky  *= tempMult;
    horizon *= tempMult;

    float overcast = clamp(uCloudCover * 0.45 + uFogWeight * 0.65 + uRainWeight * 0.82 + uThunderWeight * 0.95 + uSnowWeight * 0.60, 0.0, 1.0);
    vec3 overcastDay   = vec3(0.58, 0.64, 0.66);
    vec3 overcastNight = vec3(0.060, 0.082, 0.112);
    vec3 overcastTint  = mix(overcastDay, overcastNight, nf);
    vec3 stormDark     = mix(vec3(0.25, 0.31, 0.35), vec3(0.03, 0.045, 0.07), nf);

    zenith  = mix(zenith,  overcastTint * 0.86, overcast * 0.68);
    midSky  = mix(midSky,  overcastTint * 0.98, overcast * 0.72);
    horizon = mix(horizon, overcastTint * 1.06, overcast * 0.64);

    zenith  = mix(zenith,  stormDark * 0.85, uThunderWeight * 0.72);
    midSky  = mix(midSky,  stormDark * 1.00, uThunderWeight * 0.65);
    horizon = mix(horizon, stormDark * 1.15, uThunderWeight * 0.55);

    // Keep the clock on indigo. The reflected sky stays legible even on rainy nights.
    float lift = uMoonLevel * smoothstep(0.28, 1.0, nf);
    zenith  += vec3(0.026, 0.050, 0.071) * lift;
    midSky  += vec3(0.078, 0.121, 0.157) * lift;
    horizon += vec3(0.174, 0.203, 0.215) * lift;

    sunColor = mix(vec3(1.0, 0.95, 0.84), vec3(1.0, 0.66, 0.40), dd);
    sunColor = mix(sunColor, vec3(0.78, 0.86, 0.95), nf);
}

// Tiny pools of light inside the painted openings. Positions are measured on mid_scroll.webp.
// The wood, roof and rail must stay dark. A smooth radial bloom over the boat hides its canopy.
vec3 lanternLight(vec2 uv, vec3 paint, float water, float mask, float rain) {
    float light = smoothstep(0.34, 0.88, uNightFactor + 0.12 * uThunderWeight);
    if (light < 0.001) return vec3(0.0);
    vec3 amber = mix(vec3(1.0, 0.655, 0.315), vec3(1.0, 0.55, 0.205), uQuiet);
    if (textureSize(uMidTex, 0).x != 2960) return amber * (mask * light * 0.22);

    vec2 p = uv * vec2(2960.0, 2712.0);
    float strength = 0.0;
    if (abs(p.x - 570.0) < 45.0 && abs(p.y - 2080.0) < 85.0) {
        // Left opening of the awning, below the woven roof.
        vec2 q = p - vec2(570.0, 2055.0);
        float cabin = 1.0 - smoothstep(0.66, 1.06, length((q + vec2(0.0, 3.0)) / vec2(16.0, 18.0)));
        float wick = 1.0 - smoothstep(0.42, 1.18, length(q / vec2(3.4, 4.7)));
        float bounce = exp(-dot(q,q) / 94.0);
        float breath = 0.974 + 0.018 * sin(uTime * 1.45) + 0.008 * sin(uTime * 2.73);
        strength = cabin * (0.047 + bounce * 0.155 + wick * 0.315) * breath;
        // Several broken horizontal glints with clean water between the hull and its reflection.
        if (water > 0.03 && p.y > 2085.0) {
            float y = p.y - 2085.0;
            vec2 wave = sampleNoise(vec2(uv.x * 5.0 + uTime * 0.013, y * 0.018 - uTime * 0.027));
            float x = q.x + (wave.g - 0.5) * (14.0 + 0.28 * y);
            float width = 7.0 + wave.r * 12.0;
            float shards = smoothstep(0.43, 0.77, wave.r + 0.17 * sin(y * 1.74 + wave.g * 4.0));
            float fade = smoothstep(0.0, 10.0, y) * (1.0 - smoothstep(9.0, 68.0, y));
            strength += water * shards * fade * exp(-x*x / (width*width)) * 0.115;
        }
    } else if (abs(p.x - 1905.0) < 75.0 && abs(p.y - 1748.0) < 24.0) {
        // Paint between the pillars of the open pavilion, letting the original ink show through.
        float timber = smoothstep(0.33, 0.64, dot(paint, vec3(0.30, 0.58, 0.12)));
        float bay = 1.0 - smoothstep(8.0, 15.0, abs(p.y - 1747.0));
        float centre = 1.0 - smoothstep(7.0, 14.0, abs(p.x - 1905.0));
        float sides = 1.0 - smoothstep(6.0, 15.0, abs(abs(p.x - 1905.0) - 30.0));
        strength = timber * bay * (centre * 0.275 + sides * 0.115);
    }
    strength *= 1.0 + 0.72 * uMoonLevel + 0.24 * uQuiet;
    return amber * strength * light * (1.0 - 0.20 * rain - 0.22 * uFogWeight);
}

// Perspective-foreshortened elliptical raindrop ripples on calm Song river water (aspect ~ 3.2:1)
float evalRainRiverRipples(vec2 midUv, float rainWeight) {
    if (rainWeight < 0.03) return 0.0;
    float acc = 0.0;
    // Layer A: slightly larger foreground/mid ripples
    {
        vec2 grid = midUv * vec2(22.0, 42.0);
        vec2 cell = floor(grid);
        vec2 local = fract(grid) - 0.5;
        float rnd = hash21(cell);
        if (rnd > 0.35) {
            float t = fract(uTime * (0.55 + rnd * 0.35) + rnd * 13.7);
            vec2 offset = (vec2(hash21(cell + 19.1), hash21(cell + 47.3)) - 0.5) * 0.35;
            // Horizontal ellipse foreshortening (width 1.0 : height 3.2)
            float d = length((local - offset) * vec2(1.0, 3.2));
            float r1 = t * 0.42;
            float r2 = max(0.0, t - 0.14) * 0.38;
            float ring1 = (1.0 - smoothstep(0.0, 0.038, abs(d - r1)));
            float ring2 = (1.0 - smoothstep(0.0, 0.032, abs(d - r2))) * 0.55;
            float env = smoothstep(0.0, 0.08, t) * (1.0 - t) * (1.0 - t);
            acc += (ring1 + ring2) * env;
        }
    }
    // Layer B: finer staggered background ripples
    {
        vec2 grid = (midUv + vec2(0.37, 0.19)) * vec2(34.0, 64.0);
        vec2 cell = floor(grid);
        vec2 local = fract(grid) - 0.5;
        float rnd = hash21(cell + 71.0);
        if (rnd > 0.42) {
            float t = fract(uTime * (0.72 + rnd * 0.40) + rnd * 9.3);
            float d = length(local * vec2(1.0, 3.4));
            float ring = (1.0 - smoothstep(0.0, 0.042, abs(d - t * 0.40)));
            float env = smoothstep(0.0, 0.10, t) * (1.0 - t) * (1.0 - t);
            acc += ring * env * 0.72;
        }
    }
    return clamp(acc * rainWeight * 0.21, 0.0, 0.22);
}

void main() {
    vec2 uv = vUv;
    float topY = 1.0 - uv.y; // 0.0 top cutout -> 1.0 bottom gesture bar

    // =========================================================================
    // PASS 0: PROCEDURAL SONG-SILK SKY, SUN / MOON, STARS & INK CLOUDS
    // =========================================================================
    vec3 skyZenith, skyMid, skyHorizon, sunColor;
    evalSkyPalette(skyZenith, skyMid, skyHorizon, sunColor);

    vec3 sky = mix(skyZenith, skyMid, smoothstep(0.0, 0.42, topY));
    sky = mix(sky, skyHorizon, smoothstep(0.32, 0.78, topY));

    float viewAspect = uResolution.x / max(uResolution.y, 1.0);
    float celestialClear = 1.0 - clamp(uRainWeight * 0.9 + uThunderWeight * 0.95 + uFogWeight * 0.8 + uSnowWeight * 0.7, 0.0, 1.0);
    // On home the 4x2 widget ends at ~22.5%, the first folder row starts at 30%.
    // The second page has a taller first row. Ease into the gap below it during the swipe.
    float pageArc = smoothstep(0.05, 0.95, uScrollPos);
    vec2 moonPos = vec2(mix(0.36, 0.735 - uScrollPos * 0.39, uUnlockProgress) - uGyro.x * 0.005,
                        mix(0.349, 0.263 + 0.015 * pageArc, uUnlockProgress));
    float moonVis = smoothstep(0.62, 0.94, uNightFactor) * smoothstep(0.12, 0.94, celestialClear) * (1.0 - uCloudCover * 0.62);
    float moonlight = uMoonLevel * smoothstep(0.28, 1.0, uNightFactor);
    float dayArc = uDayArc;
    float sunX = mix(0.76, 0.24, dayArc) - (uScrollPos - 0.5) * 0.11 - uGyro.x * 0.006;
    float sunVis = (1.0 - smoothstep(0.12, 0.62, uNightFactor))
        * smoothstep(0.12, 0.94, celestialClear) * (1.0 - uCloudCover * 0.60);
    if (celestialClear > 0.02) {
        vec2 skyUv = vec2(uv.x, topY);
        float elevation = sin(dayArc * 3.14159);
        float sunHomeY = mix(0.271 - 0.012 * elevation, 0.278, pageArc);
        vec2 sunPos = vec2(sunX,
                           mix(0.37 - 0.046 * elevation, sunHomeY, uUnlockProgress));
        float rSun = length((skyUv - sunPos) * vec2(viewAspect, 1.0));
        float sunHalo = exp(-rSun * 6.2) * 0.32 + exp(-rSun * 17.0) * 0.30;
        sky = mix(sky, mix(vec3(1.0, 0.97, 0.87), sunColor, uDawnDusk), sunHalo * sunVis);
        float sunDisc = 1.0 - smoothstep(0.019, 0.022, rSun);
        sky = mix(sky, vec3(1.05, 1.026, 0.865) - vec3(0.0, 0.12, 0.26) * uDawnDusk, sunDisc * sunVis);

        float rMoon = length((skyUv - moonPos) * vec2(viewAspect, 1.0));
        vec3 silk = vec3(0.955, 0.934, 0.839);
        float moonHalo = exp(-rMoon * 9.8) * 0.16 + exp(-rMoon * 32.0) * 0.12;
        moonHalo += moonlight * exp(-rMoon * 15.0) * 0.18;
        sky += vec3(0.72, 0.82, 0.86) * moonHalo * moonVis;
        float moonDisc = 1.0 - smoothstep(0.0180, 0.0198, rMoon);
        float wisp = sampleNoise(vec2((uv.x + uScrollPos * 0.08) * 0.68 + uTime * 0.003, topY * 4.7)).r;
        float veil = smoothstep(-0.006, 0.016, topY - moonPos.y) * smoothstep(0.23, 0.78, wisp);
        sky = mix(sky, silk, moonDisc * moonVis * (0.98 - veil * 0.31));
        sky = mix(sky, silk, moonDisc * moonVis * moonlight * 0.25);

        if (moonVis > 0.001 && topY < 0.46) {
            vec2 cells = vec2(uv.x * viewAspect + uScrollPos * 0.042, topY) * 68.0;
            vec2 id = floor(cells);
            float rnd = hash21(id);
            if (rnd > 0.964) {
                vec2 centre = 0.22 + 0.56 * vec2(hash21(id + 17.0), hash21(id + 33.0));
                float twinkle = 0.80 + 0.20 * sin(uTime * (0.45 + rnd) + rnd * 470.0);
                float star = 1.0 - smoothstep(0.008, 0.074 + hash21(id + 7.0) * 0.061, length(fract(cells) - centre));
                float skyMask = (1.0 - smoothstep(0.24, 0.46, topY)) * smoothstep(0.025, 0.10, rMoon);
                sky += vec3(0.84, 0.89, 0.98) * star * moonVis * skyMask * twinkle * 0.40;
            }
        }
    }

    // Long, slowly moving strata above the ridgeline, with clear space above them.
    float cloudDrift = uTime * 0.004 * uWindSpeed;
    vec2 strandUv = vec2(uv.x * 0.33 + uScrollPos * 0.074 + cloudDrift, topY * 3.7);
    float strand = sampleNoise(strandUv).g * 0.72 + sampleNoise(strandUv * vec2(1.8, 2.1) - cloudDrift).r * 0.28;
    float haze = smoothstep(0.235, 0.40, topY) * (1.0 - smoothstep(0.43, 0.56, topY));
    sky = mix(sky, mix(vec3(1.0, 0.97, 0.89), vec3(0.5, 0.60, 0.67), uNightFactor),
              haze * smoothstep(0.40, 0.77, strand) * 0.18 * celestialClear);
    vec2 cUv1 = vec2(uv.x * 0.55 + uScrollPos * 0.08 + cloudDrift, topY * 1.54);
    vec2 cUv2 = vec2(uv.x * 1.05 + uScrollPos * 0.14 - cloudDrift * 0.55, topY * 2.70 + 0.23);
    float nCloud = sampleNoise(cUv1).r * 0.65 + sampleNoise(cUv2).g * 0.35;
    float cloudBand = smoothstep(0.02, 0.16, topY) * (1.0 - smoothstep(0.24, 0.56, topY));
    float cloudMask = smoothstep(0.68 - uCloudCover * 0.42, 0.92 - uCloudCover * 0.25, nCloud) * cloudBand;
    vec3 cloudCol = mix(vec3(0.97, 0.95, 0.90), vec3(0.98, 0.78, 0.60), uDawnDusk * 0.75);
    cloudCol = mix(cloudCol, vec3(0.16, 0.22, 0.30), uNightFactor);
    cloudCol = mix(cloudCol, vec3(0.45, 0.51, 0.55), max(uRainWeight, uThunderWeight) * 0.68 * (1.0 - uNightFactor * 0.6));
    cloudCol += vec3(0.075, 0.095, 0.11) * moonlight;
    sky = mix(sky, cloudCol, cloudMask * (0.19 + uCloudCover * 0.50));

    if (uLightning > 0.005) {
        float boltGlow = exp(-length((vec2(uv.x, topY) - vec2(0.62, 0.34)) * vec2(1.1, 1.8)) * 2.6);
        sky += vec3(0.68, 0.78, 0.96) * boltGlow * uLightning * 0.85;
    }

    vec3 col = sky;

    // Shared 4D scene lighting tint
    vec3 dayLight   = vec3(1.00, 1.00, 1.005);
    vec3 duskLight  = vec3(1.045, 0.860, 0.797);
    vec3 nightLight = vec3(0.251, 0.405, 0.560);

    vec3 sceneLight = mix(dayLight, nightLight, uNightFactor);
    sceneLight = mix(sceneLight, duskLight, uDawnDusk * 0.72);
    float coldF = (1.0 - smoothstep(0.0, 0.38, uTempNorm));
    float warmF = smoothstep(0.62, 1.0, uTempNorm);
    sceneLight *= mix(vec3(1.0), vec3(0.90, 0.97, 1.08), coldF * 0.55);
    sceneLight *= mix(vec3(1.0), vec3(1.06, 1.00, 0.91), warmF * 0.50);

    // Rain / storm environmental wetness (deepens ink atmosphere across the entire painting)
    float rainEnv = clamp(max(uRainWeight, uThunderWeight), 0.0, 1.0);
    sceneLight *= mix(vec3(1.0), vec3(0.76, 0.81, 0.84), rainEnv * 0.88);
    // Ambient reflected light reaches the shaded banks. Reserve stronger highlights
    // for pale painted surfaces so that pine needles and the bridge retain their ink.
    sceneLight += vec3(0.135, 0.145, 0.13) * moonlight * (1.0 + 0.24 * rainEnv);

    // =========================================================================
    // PASS 1: FAR CELADON MOUNTAINS (0.25x Parallax)
    // =========================================================================
    float farSpan = min(1.0, viewAspect * uMidCrop.w / uMidAspect.y);
    float farCentre = 0.5 + (uScrollPos - 0.5) * (1.0 - farSpan) * 0.32 + uGyro.x * 0.005;
    farCentre = clamp(farCentre, farSpan * 0.5, 1.0 - farSpan * 0.5);
    vec2 farUv = vec2(farCentre + (uv.x - 0.5) * farSpan,
                      0.5 + (uMidCrop.y - 0.5) * 0.65 + (topY - 0.5) * uMidCrop.w);
    vec4 farSample = texture(uFarTex, farUv);
    if (farSample.a > 0.005) {
        float farInk = smoothstep(0.012, 0.110, farSample.g - farSample.r);
        vec3 farRgb = (farSample.rgb + vec3(-0.128, -0.030, 0.054) * farInk * (0.45 + 0.55 * uPigment) * (1.0 - 0.25 * uNightFactor)) * sceneLight;
        farRgb += vec3(0.035, 0.056, 0.070) * moonlight * farSample.g;
        farRgb += sunColor * uDawnDusk * 0.14 * (1.0 - farSample.r * 0.3);
        float farHaze = clamp(0.115 + uFogWeight * 0.42 + rainEnv * 0.28 + uValleyMist * 0.19, 0.0, 0.86);
        farRgb = mix(farRgb, skyHorizon, farHaze);
        farRgb += vec3(0.35, 0.45, 0.65) * uLightning * 0.28 * (1.0 - farSample.a * 0.5);
        col = mix(col, farRgb, farSample.a);
    }

    // =========================================================================
    // INTER-LAYER DRIFTING VALLEY MIST + FAR RAIN-MIST CURTAINS (Behind Midground!)
    // =========================================================================
    float mistDrift = uTime * 0.006 * (0.6 + uWindSpeed * 0.4);
    float nMist1 = sampleNoise(vec2(uv.x * 0.75 + uScrollPos * 0.25 + mistDrift, topY * 1.8)).r;
    float nMist2 = sampleNoise(vec2(uv.x * 1.45 + uScrollPos * 0.35 - mistDrift * 0.6, topY * 2.6 + 0.4)).g;
    float mistPattern = smoothstep(0.25, 0.85, nMist1 * 0.6 + nMist2 * 0.4);
    float valleyBand = smoothstep(0.26, 0.48, topY) * (1.0 - smoothstep(0.52, 0.76, topY));
    float unlockMistBoost = sin(uUnlockProgress * 3.14159) * 0.18;
    float mistDensity = clamp(0.06 + uFogWeight * 0.45 + rainEnv * 0.21 + uValleyMist * 0.36 + unlockMistBoost, 0.0, 0.80);
    vec3 mistColor = mix(skyHorizon, vec3(0.90, 0.92, 0.89), 0.30 * (1.0 - uNightFactor));
    mistColor = mix(mistColor, vec3(0.61, 0.73, 0.77), 0.32 * moonlight);
    col = mix(col, mistColor, mistPattern * valleyBand * mistDensity);

    // Depth Plane 1 of Song Ink Rain: soft tilted rain-mist curtains behind Midground
    if (rainEnv > 0.04) {
        float slant = 0.16 + 0.04 * uWindSpeed;
        vec2 rvUv1 = vec2(uv.x * 4.2 + topY * slant * 3.5 + uTime * 0.05, topY * 0.75 - uTime * 0.38);
        vec2 rvUv2 = vec2(uv.x * 7.8 + topY * slant * 5.2 - uTime * 0.03, topY * 1.10 - uTime * 0.56);
        float curtain = sampleNoise(rvUv1).r * 0.6 + sampleNoise(rvUv2).g * 0.4;
        float curtainMask = smoothstep(0.32, 0.82, curtain) * smoothstep(0.02, 0.22, topY) * (1.0 - smoothstep(0.58, 0.92, topY));
        vec3 curtainCol = mix(vec3(0.68, 0.74, 0.76), vec3(0.22, 0.30, 0.38), uNightFactor);
        col = mix(col, curtainCol, curtainMask * rainEnv * 0.13);
    }

    // =========================================================================
    // PASS 2: MID HERO TWIN-SCROLL LANDSCAPE + SEMANTIC MASKS (1.0x Scroll)
    // =========================================================================
    vec2 midUv = clamp(uMidCrop.xy + (vec2(uv.x, topY) - 0.5) * uMidCrop.zw, vec2(0.001), vec2(0.999));
    vec4 midSample = texture(uMidTex, midUv);
    vec3 envMask   = texture(uMaskEnvTex, midUv).rgb; // R=Foliage, G=SnowCatch, B=RiverWater
    float emissive = texture(uMaskEmissiveTex, midUv).r;

    float foliageMask = envMask.r;
    float snowMask    = envMask.g;
    float waterMask   = envMask.b;

    // The same shaft of light crosses the hills and breaks up on the water.
    // Low-frequency cloud shadow moves independently of the pigment fixed to the scroll.
    float sunOffset = (uv.x - sunX) * viewAspect;
    float shaft = exp(-sunOffset * sunOffset * 26.0);
    float shade = smoothstep(0.33, 0.77, nCloud) * (0.22 + uCloudCover * 0.48);
    float keyLight = sunVis * (1.0 - shade);
    float lowSun = 1.0 - smoothstep(0.0, 0.88, uSolarElev);
    if (midSample.a > 0.005) {
        vec3 midRgb = midSample.rgb;
        float reflectedLight = 0.0;
        float dryLand = 1.0 - smoothstep(0.06, 0.75, waterMask);
        float land = dryLand * (1.0 - 0.83 * foliageMask);
        float mineral = uPigment * mix(0.67, 1.0, smoothstep(0.53, 0.69, midUv.y));
        float grain = sampleNoise(midUv * vec2(22.0, 20.0)).r - 0.5;
        midRgb = rockPigment(midRgb, land * mineral * (1.0 - 0.36 * uNightFactor - 0.07 * rainEnv), grain);
        // Read the large brush marks from the existing mip chain. Broad strokes, not a
        // per-screen emboss or a sharpening outline; the facing direction changes at noon.
        vec2 brush = vec2(mix(0.007, -0.007, dayArc), -0.0045);
        vec4 litSide = textureLod(uMidTex, midUv + brush, 4.0);
        vec4 darkSide = textureLod(uMidTex, midUv - brush, 4.0);
        vec3 inkY = vec3(0.24, 0.67, 0.09);
        float aspectLight = clamp(dot(litSide.rgb - darkSide.rgb, inkY) * 2.8, -0.7, 0.7);
        float relief = litSide.a * darkSide.a * aspectLight;
        float baseY = dot(midSample.rgb, inkY);
        float face = smoothstep(0.135, 0.53, baseY) * (1.0 - smoothstep(0.74, 0.94, baseY));
        float exposure = keyLight * (relief * 0.215 + (shaft - 0.49) * 0.112 - shade * 0.09);
        vec3 gold = mix(vec3(1.0, 0.89, 0.606), vec3(1.0, 0.603, 0.255), lowSun);
        midRgb += mix(vec3(0.88, 0.88, 0.675), gold, smoothstep(-0.06, 0.06, exposure))
            * exposure * face * dryLand;
        // The untouched warm paper between the mountains is the brightest material.
        midRgb += gold * keyLight * shaft * smoothstep(0.76, 0.92, baseY) * 0.058 * dryLand;

        // --- A. 4-Season Foliage Transformation (R mask) ---
        if (foliageMask > 0.02) {
            float wSpring = seasonWeight(uSeasonPhase, 0.35);
            float wSummer = seasonWeight(uSeasonPhase, 1.35);
            float wAutumn = seasonWeight(uSeasonPhase, 2.35);
            float wWinter = seasonWeight(uSeasonPhase, 3.35);

            float lum = dot(midRgb, vec3(0.299, 0.587, 0.114));
            vec3 springCol = midRgb * vec3(0.95, 1.12, 0.96) + vec3(0.02, 0.04, 0.01) * lum;
            vec3 summerCol = midRgb * vec3(0.86, 1.08, 0.90);
            vec3 autumnCol = vec3(
                min(1.0, lum * 1.28 + midRgb.g * 0.25),
                lum * 0.82 + midRgb.r * 0.18,
                lum * 0.42
            );
            vec3 winterCol = mix(vec3(lum), midRgb * vec3(0.84, 0.90, 0.96), 0.36);

            vec3 seasonalFoliage =
                springCol * wSpring +
                summerCol * wSummer +
                autumnCol * wAutumn +
                winterCol * wWinter;
            seasonalFoliage /= max(wSpring + wSummer + wAutumn + wWinter, 0.001);

            midRgb = mix(midRgb, seasonalFoliage, foliageMask * 0.78);
        }

        // --- B. River Water Ripples, Sky Reflection & Perspective Elliptical Rain Rings (B mask) ---
        if (waterMask > 0.04) {
            vec2 wNoise1 = sampleNoise(vec2(midUv.x * 5.5 + uTime * 0.032 * uWindSpeed, midUv.y * 9.0 - uTime * 0.018));
            vec2 wNoise2 = sampleNoise(vec2(midUv.x * 11.0 - uTime * 0.024, midUv.y * 16.0 + uTime * 0.015));
            vec2 rippleShift = ((wNoise1 + wNoise2) - 1.0) * vec2(0.0017, 0.0009) * (1.0 + rainEnv * 0.85);

            // Interactive tap-on-water ripples (perspective-foreshortened oval 2.2:1)
            float tapRingGlow = 0.0;
            for (int i = 0; i < 6; i++) {
                vec4 rp = uRipples[i];
                if (rp.w > 0.01 && rp.z < 2.6) {
                    vec2 d = (midUv - rp.xy) * vec2(uMidAspect.x, 2.2);
                    float dist = length(d);
                    float radius = rp.z * 0.12;
                    float ring = sin((dist - radius) * 145.0) * exp(-abs(dist - radius) * 38.0);
                    float env = (1.0 - smoothstep(0.15, 2.6, rp.z)) * rp.w;
                    rippleShift += normalize(d + vec2(0.0001)) * ring * env * 0.0036;
                    tapRingGlow += max(0.0, ring) * env * 0.22;
                }
            }

            // Perspective-foreshortened 3.2:1 elliptical rain ripples on calm water ONLY
            float rainRingGlow = evalRainRiverRipples(midUv, rainEnv);
            float across = (uv.x - moonPos.x + 0.10 * (wNoise1.g - 0.5)) * viewAspect;
            float strokes = smoothstep(0.45, 0.76, sampleNoise(vec2(midUv.x * 4.0, midUv.y * 33.0 - uTime * 0.009)).g);
            reflectedLight = moonVis * waterMask * exp(-across * across * 170.0)
                * (0.012 + 0.053 * strokes) * (1.0 - smoothstep(0.82, 1.0, topY));
            // The narrow streaks follow the projected moon through both pages.
            float streak = smoothstep(0.43, 0.81, wNoise2.r + 0.19 * sin(midUv.y * 1560.0 + wNoise1.r * 8.0));
            reflectedLight += moonlight * moonVis * waterMask * exp(-across * across * 290.0)
                * (0.033 + 0.156 * strokes * streak) * (1.0 - smoothstep(0.85, 1.0, topY));

            vec3 waterSample = texture(uMidTex, clamp(midUv + rippleShift, vec2(0.001), vec2(0.999))).rgb;
            // Subtle rain water darkening for wet ink richness
            waterSample *= mix(1.0, 0.88, rainEnv);
            float fresnel = (1.0 - smoothstep(0.55, 0.95, topY)) * 0.28 + 0.10;
            vec3 waterRefl = mix(skyHorizon, skyMid, 0.30);
            // A silvery path through celadon water. Leave paper highlights, hull and
            // inked banks untouched; the same moving wave noise cuts up the reflection.
            float openWater = smoothstep(0.44, 0.95, waterMask);
            float depth = smoothstep(0.739, 0.944, midUv.y);
            float glaze = smoothstep(0.18, 0.49, waterSample.g)
                * (1.0 - smoothstep(0.61, 0.83, waterSample.r)) * openWater;
            waterSample += vec3(-0.139, -0.001, 0.040) * uPigment * glaze * (0.6 + 0.4 * depth);
            vec3 shimmerWater = mix(waterSample, waterRefl, fresnel * 0.46);
            float sunPath = sunOffset + 0.064 * (wNoise1.r - 0.50);
            float glints = smoothstep(0.47, 0.78, wNoise2.g + 0.18 * sin(midUv.y * 1890.0 + wNoise1.g * 8.0));
            shimmerWater += gold * keyLight * openWater * exp(-sunPath * sunPath * 148.0)
                * (0.037 + glints * strokes * 0.24) * (1.0 + 0.64 * lowSun);
            vec3 rippleInkCol = mix(vec3(0.80, 0.86, 0.87), vec3(0.54, 0.66, 0.78), uNightFactor);
            shimmerWater += rippleInkCol * (tapRingGlow + rainRingGlow);
            midRgb = mix(midRgb, shimmerWater, waterMask * 0.92);
        }

        // --- C. Natural Snow Accumulation (G mask) ---
        float winterW = seasonWeight(uSeasonPhase, 3.35);
        float snowAccum = clamp(uSnowWeight * 0.95 + winterW * (1.0 - smoothstep(0.06, 0.32, uTempNorm)) * 0.62, 0.0, 1.0);
        if (snowAccum > 0.02 && snowMask > 0.02) {
            float snowGrain = sampleNoise(midUv * vec2(14.0, 14.0)).r;
            float snowCoat = smoothstep(0.18, 0.78, snowMask * snowAccum + snowGrain * 0.22 * snowMask) * snowAccum;
            vec3 snowCol = mix(vec3(0.93, 0.95, 0.97), vec3(0.84, 0.89, 0.95), coldF * 0.4);
            midRgb = mix(midRgb, snowCol, snowCoat * 0.84);
        }

        // --- D. Wetness Ink Contrast & 24h Relighting ---
        if (rainEnv > 0.02) {
            // Subtle wet-stone / damp-ink saturation richness on land surfaces
            vec3 wetRich = pow(max(midRgb, vec3(0.001)), vec3(1.07));
            midRgb = mix(midRgb, wetRich, rainEnv * (1.0 - waterMask) * 0.65);
        }
        float paper = dot(midRgb, vec3(0.24, 0.67, 0.09));
        // Use the wash already painted in the valley, not a uniform white veil.
        float wash = smoothstep(0.46, 0.98, paper);
        float valley = 1.0 - smoothstep(0.705, 0.845, midUv.y);
        float shine = wash * (0.033 + 0.087 * valley) + waterMask * paper * (0.046 + 0.027 * rainEnv);
        midRgb *= sceneLight;
        midRgb += vec3(0.86, 0.99, 1.0) * shine * moonlight;
        // Catch the pale vertical strokes on the waterfall within the original artwork.
        if (moonlight > 0.0 && abs(midUv.x - 0.186) < 0.039 && midUv.y > 0.59 && midUv.y < 0.76) {
            float axis = 0.174 + smoothstep(0.595, 0.69, midUv.y) * 0.015;
            float fall = (1.0 - smoothstep(0.003, 0.021, abs(midUv.x - axis)))
                * smoothstep(0.59, 0.65, midUv.y) * (1.0 - smoothstep(0.714, 0.758, midUv.y));
            midRgb += vec3(0.105, 0.155, 0.185) * moonlight * fall * smoothstep(0.39, 0.75, paper);
        }
        midRgb += sunColor * uDawnDusk * 0.09 * (0.4 + 0.6 * snowMask) * (1.0 - waterMask * 0.5);

        float midFog = clamp(uFogWeight * 0.28 + rainEnv * 0.15 + uValleyMist * 0.27, 0.0, 0.54) * (1.0 - smoothstep(0.26, 0.86, topY));
        midRgb = mix(midRgb, mistColor, midFog);

        midRgb += vec3(0.82, 0.90, 0.91) * reflectedLight;
        midRgb += lanternLight(midUv, midSample.rgb, waterMask, emissive, rainEnv);

        col = mix(col, midRgb, midSample.a);
    }

    // Subtle foreground low-river mist veil
    float lowMistAmt = clamp(uFogWeight * 0.23 + uValleyMist * 0.14 + rainEnv * 0.08, 0.0, 0.46);
    if (lowMistAmt > 0.02) {
        float nLow = sampleNoise(vec2(uv.x * 1.1 - mistDrift * 1.4, topY * 2.4 + 0.7)).r;
        float lowBand = smoothstep(0.58, 0.78, topY) * (1.0 - smoothstep(0.82, 0.98, topY));
        col = mix(col, mistColor, nLow * lowBand * lowMistAmt);
    }

    // =========================================================================
    // PASS 3: Foreground reeds and branches at the outer edges of the scroll.
    // =========================================================================
    float partOut = 0.018 + (1.0 - uUnlockProgress) * 0.04;
    float windSway = sin(uTime * (0.9 + uWindSpeed * 0.55) + topY * 4.2) * 0.003 * min(uWindSpeed, 1.2);

    float leftFade = (1.0 - smoothstep(0.05, 0.67, uScrollPos)) * uUnlockProgress;
    if (leftFade > 0.01 && uv.x < 0.46) {
        // Keep the pine tips outside the first digit of the home clock, even at full tilt.
        float clockInset = 0.056 * (1.0 - smoothstep(0.045, 0.32, topY));
        vec2 nUvL = vec2(
            (uv.x + partOut + clockInset + uScrollPos * 0.22 + uGyro.x * 0.028 + windSway) * 1.18,
            mix(0.012, 0.988, topY) + uGyro.y * 0.011
        );
        if (nUvL.x >= 0.0 && nUvL.x <= 0.495 && nUvL.y >= 0.0 && nUvL.y <= 1.0) {
            vec4 nearL = texture(uNearTex, nUvL);
            float aL = nearL.a * leftFade * 0.88;
            vec3 nearCol = nearL.rgb * sceneLight * 0.88;
            col = mix(col, nearCol, aL);
        }
    }

    float rightFade = smoothstep(0.33, 0.95, uScrollPos) * uUnlockProgress;
    if (rightFade > 0.01 && uv.x > 0.54) {
        vec2 nUvR = vec2(
            1.0 - (1.0 - uv.x + partOut + (1.0 - uScrollPos) * 0.22 - uGyro.x * 0.028 - windSway) * 1.18,
            mix(0.012, 0.988, topY) + uGyro.y * 0.011
        );
        if (nUvR.x >= 0.505 && nUvR.x <= 1.0 && nUvR.y >= 0.0 && nUvR.y <= 1.0) {
            vec4 nearR = texture(uNearTex, nUvR);
            float aR = nearR.a * rightFade * 0.88;
            vec3 nearCol = nearR.rgb * sceneLight * 0.88;
            col = mix(col, nearCol, aR);
        }
    }

    // =========================================================================
    // PASS 4: HOME SCREEN ICON-LEGIBILITY SCRIM + SUBTLE SONG VIGNETTE + OLED DITHER
    // =========================================================================
    float iconBand = smoothstep(0.03, 0.12, topY) * (1.0 - smoothstep(0.76, 0.92, topY));
    float scrimAmt = uHomeScrim * uUnlockProgress * iconBand * (1.0 - 0.70 * smoothstep(0.30, 0.58, topY));
    if (scrimAmt > 0.001) {
        vec3 scrimTint = mix(vec3(0.93, 0.91, 0.86), vec3(0.05, 0.08, 0.12), uNightFactor);
        col = mix(col, scrimTint, scrimAmt);
    }

    float vig = (1.0 - smoothstep(0.35, 0.98, length((uv - 0.5) * vec2(1.05, 0.95))));
    col *= mix(0.90, 1.0, vig);

    col = col / (vec3(1.0) + max(col - vec3(0.88), vec3(0.0)) * 0.45);

    float d1 = hash21(gl_FragCoord.xy);
    float d2 = hash21(gl_FragCoord.xy * 1.37);
    col += (d1 - d2) * (1.0 / 255.0);

    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""

    /**
     * Unified GPU Instanced Particle System (GLES 3.00):
     * Mode 0: Mid Song Ink-Wash Rain Threads (hair-thin, organically tapered, ambient-harmonized)
     * Mode 1: Snowflakes (multi-depth bokeh)
     * Mode 2: Spring drifting petals
     * Mode 3: Autumn drifting maple leaves
     * Mode 4: Summer night breathing fireflies
     * Mode 5: Clear daytime distant gliding ink egrets (白鹭)
     * Mode 6: Near sparse defocused rain wisps (true foreground depth plane!)
     */
    const val PARTICLE_VERTEX = """#version 300 es
precision highp float;
precision highp int;

layout(location = 0) in vec2 aCorner; // (-0.5..0.5, -0.5..0.5)
layout(location = 1) in vec4 aSeed;   // (x0, y0, size, phase)

uniform vec2  uResolution;
uniform float uTime;
uniform float uScrollPos;
uniform vec2  uGyro;
uniform float uWindSpeed;
uniform int   uMode;
uniform float uIntensity;

out vec2  vLocal;
out float vAlpha;
out float vDepth;
out float vPhase;
out float vScreenY;

void main() {
    float x0 = aSeed.x;
    float y0 = aSeed.y;
    float sz = aSeed.z;
    float ph = aSeed.w;

    float depth = mix(0.45, 1.25, sz);

    vec2 pos = vec2(x0, y0);
    vec2 scalePx = vec2(8.0);
    float angle = 0.0;
    float alpha = uIntensity;

    if (uMode == 0) {
        // Mid Painterly Song Rain Threads: hair-thin 0.9-1.7px wide, varied lengths & speeds, 9-11 deg wind slant
        float fallSpeed = 1.15 + sz * 0.85 + ph * 0.25;
        float t = fract(y0 - uTime * fallSpeed + ph);
        float windTilt = 0.16 + 0.035 * uWindSpeed;
        pos.y = t;
        pos.x = fract(x0 - uTime * fallSpeed * windTilt - uScrollPos * 0.30 * depth);
        angle = -atan(windTilt);
        scalePx = vec2(1.25 + sz * 0.75, 42.0 + sz * 58.0 + ph * 20.0);
        // Subtle painterly opacity (0.11..0.23), attenuated gently near top & very bottom
        float vAtten = smoothstep(0.02, 0.18, pos.y) * (1.0 - smoothstep(0.78, 0.99, pos.y));
        alpha *= mix(0.11, 0.23, sz) * (0.65 + 0.35 * vAtten);
    } else if (uMode == 6) {
        // Near Sparse Defocused Rain Wisps (foreground depth plane, longer, softly blurred, very subtle)
        depth = 1.40;
        float fallSpeed = 2.05 + sz * 0.75;
        float t = fract(y0 - uTime * fallSpeed + ph * 1.7);
        float windTilt = 0.18 + 0.04 * uWindSpeed;
        pos.y = t;
        pos.x = fract(x0 - uTime * fallSpeed * windTilt - uScrollPos * 0.55);
        angle = -atan(windTilt);
        scalePx = vec2(3.4 + sz * 1.8, 95.0 + sz * 65.0);
        alpha *= mix(0.06, 0.12, sz);
    } else if (uMode == 1) {
        // Silent multi-depth snowflakes
        float fallSpeed = 0.075 + sz * 0.085;
        float t = fract(y0 - uTime * fallSpeed);
        float sway = sin(uTime * (0.9 + ph * 1.1) + ph * 6.283) * 0.035 * uWindSpeed;
        pos.y = t;
        pos.x = fract(x0 + sway + uTime * 0.015 * uWindSpeed - uScrollPos * 0.45 * depth);
        scalePx = vec2(6.0 + sz * 12.0);
        alpha *= mix(0.32, 0.80, sz);
    } else if (uMode == 2 || uMode == 3) {
        // Spring petals (2) & Autumn leaves (3)
        float fallSpeed = (uMode == 2) ? (0.045 + sz * 0.04) : (0.055 + sz * 0.05);
        float t = fract(y0 - uTime * fallSpeed);
        float flutter = sin(uTime * (1.2 + ph) + ph * 6.283) * 0.06;
        pos.y = t;
        pos.x = fract(x0 + flutter + uTime * 0.032 * uWindSpeed - uScrollPos * 0.55 * depth);
        angle = sin(uTime * 1.8 + ph * 10.0) * 1.2 + uTime * 0.35;
        scalePx = (uMode == 2) ? vec2(11.0 + sz * 9.0, 7.0 + sz * 6.0) : vec2(14.0 + sz * 11.0, 10.0 + sz * 7.0);
        alpha *= mix(0.38, 0.78, sz);
    } else if (uMode == 4) {
        // Summer night fireflies hovering gently over lower bank & river
        float bx = fract(x0 - uScrollPos * 0.65 * depth + sin(uTime * 0.25 + ph * 6.283) * 0.05);
        float by = 0.12 + y0 * 0.34 + cos(uTime * 0.35 + ph * 9.1) * 0.03;
        pos = vec2(bx, by);
        float pulse = 0.20 + 0.80 * pow(0.5 + 0.5 * sin(uTime * (1.3 + ph * 1.4) + ph * 12.0), 2.5);
        scalePx = vec2(6.0 + sz * 9.0);
        alpha *= pulse * 0.42;
    } else {
        // Mode 5: Minimalist distant gliding Song ink egrets (白鹭) in upper-mid valley sky
        float glide = fract(x0 + uTime * (0.018 + sz * 0.008) - uScrollPos * 0.20);
        float arcY = 0.58 + y0 * 0.10 + sin(glide * 6.283 + ph) * 0.025;
        pos = vec2(glide, arcY);
        scalePx = vec2(26.0 + sz * 14.0, 14.0 + sz * 7.0);
        alpha *= 0.50;
    }

    pos += uGyro * vec2(-0.018, 0.010) * depth;

    float c = cos(angle);
    float s = sin(angle);
    vec2 rot = vec2(aCorner.x * c - aCorner.y * s, aCorner.x * s + aCorner.y * c);
    // Keep the same visual size in the portrait studio and the full display.
    float pixelScale = clamp(uResolution.y / 2712.0, 0.30, 1.5);
    scalePx *= pixelScale;
    if (uMode == 0 || uMode == 6) scalePx.x = max(scalePx.x, 1.05);
    if (uMode < 4 || uMode == 6) alpha *= mix(0.35, 1.0, smoothstep(0.04, 0.22, 1.0 - pos.y));
    vec2 offsetNdc = (rot * scalePx) / max(uResolution, vec2(1.0)) * 2.0;

    vec2 ndc = pos * 2.0 - 1.0 + offsetNdc;
    gl_Position = vec4(ndc, 0.0, 1.0);

    vLocal = aCorner * 2.0; // -1..1
    vAlpha = alpha;
    vDepth = sz;
    vPhase = ph;
    vScreenY = pos.y; // 0 bottom -> 1 top
}
"""

    const val PARTICLE_FRAGMENT = """#version 300 es
precision highp float;
precision highp int;

in vec2  vLocal;
in float vAlpha;
in float vDepth;
in float vPhase;
in float vScreenY;

uniform float uTime;
uniform float uNightFactor;
uniform int   uMode;

out vec4 fragColor;

void main() {
    float r = length(vLocal);
    if (uMode != 5 && uMode != 0 && uMode != 6 && r > 1.0) discard;

    vec3 col = vec3(1.0);
    float mask = 0.0;

    if (uMode == 0) {
        // Mid Painterly Song Rain Thread: hair-thin anti-aliased core + organic head/tail taper
        float across = exp(-vLocal.x * vLocal.x * 9.5);
        // Asymmetric taper: soft leading drop head (vLocal.y=-1), long whisper-thin fading tail (vLocal.y=+1)
        float along = smoothstep(-1.0, -0.45, vLocal.y) * (1.0 - smoothstep(-0.55, 1.0, vLocal.y));
        mask = across * along;
        // Color-harmonized to Song ink-celadon sky & wet mountain mist (NEVER harsh pure white!)
        vec3 daySkyRain   = vec3(0.70, 0.77, 0.78);
        vec3 dayRockRain  = vec3(0.56, 0.64, 0.66);
        vec3 dayRainCol   = mix(dayRockRain, daySkyRain, smoothstep(0.25, 0.75, vScreenY));
        vec3 nightRainCol = vec3(0.40, 0.52, 0.63);
        col = mix(dayRainCol, nightRainCol, uNightFactor);
    } else if (uMode == 6) {
        // Near Defocused Rain Wisp: wider soft Gaussian cross-section, misty wet-silk transparency
        float across = exp(-vLocal.x * vLocal.x * 3.8);
        float along = smoothstep(-1.0, -0.25, vLocal.y) * (1.0 - smoothstep(-0.35, 1.0, vLocal.y));
        mask = across * along;
        col = mix(vec3(0.66, 0.73, 0.75), vec3(0.36, 0.48, 0.58), uNightFactor);
    } else if (uMode == 1) {
        float softness = mix(0.25, 0.72, vDepth);
        mask = 1.0 - smoothstep(softness * 0.4, 1.0, r);
        col = mix(vec3(0.96, 0.97, 0.99), vec3(0.76, 0.84, 0.94), uNightFactor);
    } else if (uMode == 2) {
        vec2 p = vLocal;
        p.y += p.x * p.x * 0.35;
        float d = length(p * vec2(1.0, 1.35));
        mask = (1.0 - smoothstep(0.45, 0.92, d));
        col = mix(vec3(0.98, 0.86, 0.88), vec3(0.58, 0.56, 0.66), uNightFactor * 0.75);
    } else if (uMode == 3) {
        vec2 p = vLocal;
        float a = atan(p.y, p.x);
        float lobes = 0.72 + 0.24 * cos(a * 3.0);
        mask = 1.0 - smoothstep(lobes * 0.55, lobes, r);
        vec3 leafDay = mix(vec3(0.80, 0.35, 0.22), vec3(0.88, 0.62, 0.26), vPhase);
        col = mix(leafDay, leafDay * 0.42, uNightFactor);
    } else if (uMode == 4) {
        float core = exp(-r * r * 6.5);
        float halo = exp(-r * r * 2.2) * 0.55;
        mask = core + halo;
        col = vec3(1.00, 0.86, 0.42);
    } else {
        float flap = sin(uTime * 4.5 + vPhase * 12.0) * 0.32;
        float wingCurve = abs(vLocal.x) * (0.45 + flap) - 0.15 - vLocal.x * vLocal.x * 0.35;
        float dy = abs(vLocal.y - wingCurve);
        float wing = (1.0 - smoothstep(0.05, 0.24, dy)) * (1.0 - smoothstep(0.25, 1.0, abs(vLocal.x)));
        if (wing < 0.02) discard;
        mask = wing;
        col = mix(vec3(0.22, 0.30, 0.32), vec3(0.75, 0.82, 0.88), uNightFactor);
    }

    float finalA = clamp(mask * vAlpha, 0.0, 1.0);
    if (finalA < 0.004) discard;
    fragColor = vec4(col * finalA, finalA); // premultiplied output
}
"""
}
