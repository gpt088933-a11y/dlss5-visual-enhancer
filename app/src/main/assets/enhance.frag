#ifdef EXTERNAL
#extension GL_OES_EGL_image_external : require
#endif
precision highp float;
// Effects pass. The sharpening is a port of RCAS from AMD FidelityFX Super
// Resolution 1.0, MIT license, see licenses/FSR-LICENSE.txt.
#ifdef EXTERNAL
// native resolution: read the captured frame directly, with no extra passes
uniform samplerExternalOES uImage;
uniform mat4 uTex;
#else
uniform sampler2D uImage;
#endif
uniform vec2 uStep, uOutSize;
uniform float uPixel, uLevels;
uniform float uSharp, uClarity, uGlow, uSat, uCon, uBright, uWarm, uVig, uScan, uCompare;
varying vec2 vUv;

vec3 sampleAt(vec2 uv) {
#ifdef EXTERNAL
    return texture2D(uImage, (uTex * vec4(uv, 0.0, 1.0)).xy).rgb;
#else
    return texture2D(uImage, uv).rgb;
#endif
}

vec3 tap(float x, float y) {
    return sampleAt(vUv + vec2(x, y) * uStep);
}

void main() {
    vec3 c = tap(0.0, 0.0);
    if (uCompare > 0.5 && vUv.x < 0.5) {
        gl_FragColor = vec4(vUv.x > 0.498 ? vec3(1.0) : c, 1.0);
        return;
    }
    vec3 col = c;
    if (uPixel > 1.0) {
        // pixel art: every block shows the colour at its centre
        vec2 block = (floor(vUv * uOutSize / uPixel) + 0.5) * uPixel / uOutSize;
        col = sampleAt(block);
    } else if (uSharp > 0.0) {
        vec3 b = tap(0.0, -1.0), d = tap(-1.0, 0.0), f = tap(1.0, 0.0), h = tap(0.0, 1.0);
        vec3 mn = min(min(b, d), min(f, h));
        vec3 mx = max(max(b, d), max(f, h));
        vec3 hitMin = min(mn, c) / max(4.0 * mx, vec3(0.001));
        vec3 hitMax = (1.0 - max(mx, c)) / min(4.0 * mn - 4.0, vec3(-0.001));
        vec3 lobes = max(-hitMin, hitMax);
        float lobe = max(-0.1875, min(max(lobes.r, max(lobes.g, lobes.b)), 0.0)) * uSharp;
        col = (lobe * (b + d + f + h) + c) / (4.0 * lobe + 1.0);
    }
    if (uPixel <= 1.0 && uClarity + uGlow > 0.0) {
        // wider neighbourhood for local contrast and glow
        vec3 far = (tap(6.0, 6.0) + tap(-6.0, 6.0) + tap(6.0, -6.0) + tap(-6.0, -6.0)) * 0.25;
        col += (c - far) * uClarity * 0.6;
        col += max(far - 0.6, 0.0) * uGlow * 1.2;
    }
    float luma = dot(col, vec3(0.2126, 0.7152, 0.0722));
    col = mix(vec3(luma), col, uSat);
    col = (col - 0.5) * uCon + 0.5 + uBright;
    col *= vec3(1.0 + uWarm, 1.0, 1.0 - uWarm);
    if (uLevels > 0.0) col = floor(clamp(col, 0.0, 1.0) * uLevels + 0.5) / uLevels;
    vec2 d = vUv - 0.5;
    col *= 1.0 - uVig * smoothstep(0.25, 0.75, length(d));
    col *= 1.0 - uScan * step(2.0, mod(gl_FragCoord.y, 4.0));
    gl_FragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
