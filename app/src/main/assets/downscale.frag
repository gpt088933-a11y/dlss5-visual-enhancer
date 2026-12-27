#extension GL_OES_EGL_image_external : require
precision highp float;
// Makes the low resolution source for the performance modes. The capture itself
// stays at full size: resizing it crops the picture when one app is shared.
uniform samplerExternalOES uImage;
uniform mat4 uTex;
uniform vec2 uStep;
varying vec2 vUv;

vec3 tap(float x, float y) {
    return texture2D(uImage, (uTex * vec4(vUv + vec2(x, y) * uStep, 0.0, 1.0)).xy).rgb;
}

void main() {
    // four taps inside the output pixel, so thin lines do not drop out
    gl_FragColor = vec4((tap(-0.25, -0.25) + tap(0.25, -0.25)
            + tap(-0.25, 0.25) + tap(0.25, 0.25)) * 0.25, 1.0);
}
