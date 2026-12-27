#extension GL_OES_EGL_image_external : require
precision highp float;
uniform samplerExternalOES uImage;
uniform vec2 uStep;
uniform float uSharp, uClarity, uGlow, uSat, uCon, uBright, uWarm, uVig, uScan, uCompare;
varying vec2 vUv;
varying float vX;

vec3 tap(float x, float y) {
    return texture2D(uImage, vUv + vec2(x, y) * uStep).rgb;
}

void main() {
    vec3 c = tap(0.0, 0.0);
    if (uCompare > 0.5 && vX < 0.5) {
        gl_FragColor = vec4(vX > 0.498 ? vec3(1.0) : c, 1.0);
        return;
    }
    // contrast-adaptive sharpening: less on edges that are already strong
    vec3 n = tap(0.0, 1.0), s = tap(0.0, -1.0), e = tap(1.0, 0.0), w = tap(-1.0, 0.0);
    vec3 lo = min(c, min(min(n, s), min(e, w)));
    vec3 hi = max(c, max(max(n, s), max(e, w)));
    vec3 amount = sqrt(clamp(min(lo, 1.0 - hi) / max(hi, vec3(0.001)), 0.0, 1.0));
    vec3 k = -amount * uSharp * 0.2;
    vec3 col = clamp((c + k * (n + s + e + w)) / (1.0 + 4.0 * k), 0.0, 1.0);
    // wider neighbourhood for local contrast and glow
    vec3 far = (tap(6.0, 6.0) + tap(-6.0, 6.0) + tap(6.0, -6.0) + tap(-6.0, -6.0)) * 0.25;
    col += (c - far) * uClarity * 0.6;
    col += max(far - 0.6, 0.0) * uGlow * 1.2;
    float luma = dot(col, vec3(0.2126, 0.7152, 0.0722));
    col = mix(vec3(luma), col, uSat);
    col = (col - 0.5) * uCon + 0.5 + uBright;
    col *= vec3(1.0 + uWarm, 1.0, 1.0 - uWarm);
    vec2 d = vec2(vX, vUv.y) - 0.5;
    col *= 1.0 - uVig * smoothstep(0.25, 0.75, length(d));
    col *= 1.0 - uScan * step(2.0, mod(gl_FragCoord.y, 4.0));
    gl_FragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
