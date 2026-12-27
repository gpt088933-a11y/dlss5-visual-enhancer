#extension GL_OES_EGL_image_external : require
precision highp float;
// Upscaling pass. EASU is a GLSL ES port of AMD FidelityFX Super Resolution 1.0
// (ffx_fsr1.h), Copyright (c) 2021 Advanced Micro Devices, Inc. MIT license,
// see licenses/FSR-LICENSE.txt.
uniform samplerExternalOES uImage;
uniform mat4 uTex;
uniform vec2 uInSize;
uniform float uFsr;
varying vec2 vUv;

vec3 load(vec2 pixel) {
    return texture2D(uImage, (uTex * vec4(pixel / uInSize, 0.0, 1.0)).xy).rgb;
}
float luma2(vec3 c) { return c.b * 0.5 + c.r * 0.5 + c.g; }

void setF(inout vec2 dir, inout float len, float w,
          float a, float b, float c, float d, float e) {
    float lenX = max(abs(d - c), abs(c - b));
    float dirX = d - b;
    dir.x += dirX * w;
    lenX = clamp(abs(dirX) / max(lenX, 1.0 / 32768.0), 0.0, 1.0);
    len += lenX * lenX * w;
    float lenY = max(abs(e - c), abs(c - a));
    float dirY = e - a;
    dir.y += dirY * w;
    lenY = clamp(abs(dirY) / max(lenY, 1.0 / 32768.0), 0.0, 1.0);
    len += lenY * lenY * w;
}

void tapF(inout vec3 aC, inout float aW, vec2 off, vec2 dir, vec2 len,
          float lob, float clp, vec3 c) {
    vec2 v = vec2(off.x * dir.x + off.y * dir.y, off.x * -dir.y + off.y * dir.x) * len;
    float d2 = min(dot(v, v), clp);
    float wB = 0.4 * d2 - 1.0;
    float wA = lob * d2 - 1.0;
    wB *= wB;
    wA *= wA;
    float w = (25.0 / 16.0 * wB - (25.0 / 16.0 - 1.0)) * wA;
    aC += c * w;
    aW += w;
}

void main() {
    if (uFsr < 0.5) {
        gl_FragColor = vec4(texture2D(uImage, (uTex * vec4(vUv, 0.0, 1.0)).xy).rgb, 1.0);
        return;
    }
    vec2 pp = vUv * uInSize - 0.5;
    vec2 fp = floor(pp);
    pp -= fp;
    vec2 o = fp + 0.5;
    vec3 b = load(o + vec2(0.0, -1.0)), c = load(o + vec2(1.0, -1.0));
    vec3 e = load(o + vec2(-1.0, 0.0)), f = load(o);
    vec3 g = load(o + vec2(1.0, 0.0)), h = load(o + vec2(2.0, 0.0));
    vec3 i = load(o + vec2(-1.0, 1.0)), j = load(o + vec2(0.0, 1.0));
    vec3 k = load(o + vec2(1.0, 1.0)), l = load(o + vec2(2.0, 1.0));
    vec3 n = load(o + vec2(0.0, 2.0)), p = load(o + vec2(1.0, 2.0));
    float bL = luma2(b), cL = luma2(c), eL = luma2(e), fL = luma2(f), gL = luma2(g);
    float hL = luma2(h), iL = luma2(i), jL = luma2(j), kL = luma2(k), lL = luma2(l);
    float nL = luma2(n), oL = luma2(p);

    vec2 dir = vec2(0.0);
    float len = 0.0;
    setF(dir, len, (1.0 - pp.x) * (1.0 - pp.y), bL, eL, fL, gL, jL);
    setF(dir, len, pp.x * (1.0 - pp.y), cL, fL, gL, hL, kL);
    setF(dir, len, (1.0 - pp.x) * pp.y, fL, iL, jL, kL, nL);
    setF(dir, len, pp.x * pp.y, gL, jL, kL, lL, oL);

    float dirR = dot(dir, dir);
    if (dirR < 1.0 / 32768.0) dir = vec2(1.0, 0.0);
    else dir *= inversesqrt(dirR);
    len *= 0.5;
    len *= len;
    float stretch = dot(dir, dir) / max(abs(dir.x), abs(dir.y));
    vec2 len2 = vec2(1.0 + (stretch - 1.0) * len, 1.0 - 0.5 * len);
    float lob = 0.5 + ((1.0 / 4.0 - 0.04) - 0.5) * len;
    float clp = 1.0 / lob;

    vec3 aC = vec3(0.0);
    float aW = 0.0;
    tapF(aC, aW, vec2(0.0, -1.0) - pp, dir, len2, lob, clp, b);
    tapF(aC, aW, vec2(1.0, -1.0) - pp, dir, len2, lob, clp, c);
    tapF(aC, aW, vec2(-1.0, 1.0) - pp, dir, len2, lob, clp, i);
    tapF(aC, aW, vec2(0.0, 1.0) - pp, dir, len2, lob, clp, j);
    tapF(aC, aW, vec2(0.0, 0.0) - pp, dir, len2, lob, clp, f);
    tapF(aC, aW, vec2(-1.0, 0.0) - pp, dir, len2, lob, clp, e);
    tapF(aC, aW, vec2(1.0, 1.0) - pp, dir, len2, lob, clp, k);
    tapF(aC, aW, vec2(2.0, 1.0) - pp, dir, len2, lob, clp, l);
    tapF(aC, aW, vec2(2.0, 0.0) - pp, dir, len2, lob, clp, h);
    tapF(aC, aW, vec2(1.0, 0.0) - pp, dir, len2, lob, clp, g);
    tapF(aC, aW, vec2(1.0, 2.0) - pp, dir, len2, lob, clp, p);
    tapF(aC, aW, vec2(0.0, 2.0) - pp, dir, len2, lob, clp, n);

    vec3 lo = min(min(f, g), min(j, k));
    vec3 hi = max(max(f, g), max(j, k));
    gl_FragColor = vec4(min(hi, max(lo, aC / aW)), 1.0);
}
