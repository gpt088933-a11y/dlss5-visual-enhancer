package com.gameglow;

import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.function.Consumer;

/** Draws captured frames through the enhancement shader on its own thread. */
final class Renderer {
    private static final String VERTEX =
            "attribute vec2 aPos;\n"
            + "uniform mat4 uTex;\n"
            + "varying vec2 vUv;\n"
            + "varying float vX;\n"
            + "void main() {\n"
            + "  vec2 uv = aPos * 0.5 + 0.5;\n"
            + "  vUv = (uTex * vec4(uv, 0.0, 1.0)).xy;\n"
            + "  vX = uv.x;\n"
            + "  gl_Position = vec4(aPos, 0.0, 1.0);\n"
            + "}\n";

    private static final String FRAGMENT =
            "#extension GL_OES_EGL_image_external : require\n"
            + "precision highp float;\n"
            + "uniform samplerExternalOES uImage;\n"
            + "uniform vec2 uStep;\n"
            + "uniform float uSharp, uSat, uCon, uBright, uWarm, uVig, uScan, uCompare;\n"
            + "varying vec2 vUv;\n"
            + "varying float vX;\n"
            + "void main() {\n"
            + "  vec3 c = texture2D(uImage, vUv).rgb;\n"
            + "  if (uCompare > 0.5 && vX < 0.5) {\n"
            + "    gl_FragColor = vec4(vX > 0.498 ? vec3(1.0) : c, 1.0);\n"
            + "    return;\n"
            + "  }\n"
            // contrast-adaptive sharpening: less on edges that are already strong
            + "  vec3 n = texture2D(uImage, vUv + vec2(0.0, uStep.y)).rgb;\n"
            + "  vec3 s = texture2D(uImage, vUv - vec2(0.0, uStep.y)).rgb;\n"
            + "  vec3 e = texture2D(uImage, vUv + vec2(uStep.x, 0.0)).rgb;\n"
            + "  vec3 w = texture2D(uImage, vUv - vec2(uStep.x, 0.0)).rgb;\n"
            + "  vec3 lo = min(c, min(min(n, s), min(e, w)));\n"
            + "  vec3 hi = max(c, max(max(n, s), max(e, w)));\n"
            + "  vec3 amount = sqrt(clamp(min(lo, 1.0 - hi) / max(hi, vec3(0.001)), 0.0, 1.0));\n"
            + "  vec3 k = -amount * uSharp * 0.2;\n"
            + "  c = clamp((c + k * (n + s + e + w)) / (1.0 + 4.0 * k), 0.0, 1.0);\n"
            + "  float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));\n"
            + "  c = mix(vec3(luma), c, uSat);\n"
            + "  c = (c - 0.5) * uCon + 0.5 + uBright;\n"
            + "  c *= vec3(1.0 + uWarm, 1.0, 1.0 - uWarm);\n"
            + "  vec2 d = vec2(vX, vUv.y) - 0.5;\n"
            + "  c *= 1.0 - uVig * smoothstep(0.25, 0.75, length(d));\n"
            + "  c *= 1.0 - uScan * step(2.0, mod(gl_FragCoord.y, 4.0));\n"
            + "  gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);\n"
            + "}\n";

    private final HandlerThread thread = new HandlerThread("gameglow-gl");
    private final Handler gl;
    private final Settings settings;
    private final Surface output;

    private EGLDisplay egl;
    private EGLContext context;
    private EGLSurface window;
    private SurfaceTexture texture;
    private Surface input;
    private int program, outW, outH, inW = 1, inH = 1;
    private final float[] matrix = new float[16];
    private FloatBuffer quad;

    Renderer(Surface out, Settings s, int w, int h, Consumer<Surface> ready) {
        output = out;
        settings = s;
        outW = w;
        outH = h;
        thread.start();
        gl = new Handler(thread.getLooper());
        gl.post(() -> {
            try {
                init();
                ready.accept(input);
            } catch (RuntimeException e) {
                Log.e("GameGlow", "GL setup failed", e);
            }
        });
    }

    void resize(int w, int h) {
        gl.post(() -> {
            if (texture == null) return;
            inW = w;
            inH = h;
            texture.setDefaultBufferSize(w, h);
        });
    }

    void setOutputSize(int w, int h) {
        gl.post(() -> {
            outW = w;
            outH = h;
        });
    }

    void release() {
        gl.post(() -> {
            if (texture != null) texture.release();
            if (input != null) input.release();
            if (egl != null) {
                EGL14.eglMakeCurrent(egl, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_CONTEXT);
                EGL14.eglDestroySurface(egl, window);
                EGL14.eglDestroyContext(egl, context);
            }
            output.release();
        });
        thread.quitSafely();
    }

    private void init() {
        egl = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] version = new int[2];
        EGL14.eglInitialize(egl, version, 0, version, 1);
        int[] attrs = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_NONE};
        EGLConfig[] configs = new EGLConfig[1];
        int[] count = new int[1];
        EGL14.eglChooseConfig(egl, attrs, 0, configs, 0, 1, count, 0);
        if (count[0] == 0) throw new RuntimeException("no EGL config");
        context = EGL14.eglCreateContext(egl, configs[0], EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
        window = EGL14.eglCreateWindowSurface(egl, configs[0], output,
                new int[]{EGL14.EGL_NONE}, 0);
        EGL14.eglMakeCurrent(egl, window, window, context);

        program = GLES20.glCreateProgram();
        GLES20.glAttachShader(program, compile(GLES20.GL_VERTEX_SHADER, VERTEX));
        GLES20.glAttachShader(program, compile(GLES20.GL_FRAGMENT_SHADER, FRAGMENT));
        GLES20.glBindAttribLocation(program, 0, "aPos");
        GLES20.glLinkProgram(program);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException(GLES20.glGetProgramInfoLog(program));

        quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer();
        quad.put(new float[]{-1, -1, 1, -1, -1, 1, 1, 1}).position(0);

        int[] id = new int[1];
        GLES20.glGenTextures(1, id, 0);
        int target = GLES11Ext.GL_TEXTURE_EXTERNAL_OES;
        GLES20.glBindTexture(target, id[0]);
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

        texture = new SurfaceTexture(id[0]);
        texture.setOnFrameAvailableListener(t -> draw(), gl);
        input = new Surface(texture);
    }

    private static int compile(int type, String source) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException(GLES20.glGetShaderInfoLog(shader));
        return shader;
    }

    private void uniform(String name, float value) {
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, name), value);
    }

    private void draw() {
        texture.updateTexImage();
        texture.getTransformMatrix(matrix);
        GLES20.glViewport(0, 0, outW, outH);
        GLES20.glUseProgram(program);
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uTex"), 1, false, matrix, 0);
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "uStep"), 1f / inW, 1f / inH);
        int[] v = settings.v;
        uniform("uSharp", v[Settings.SHARP] / 100f);
        uniform("uSat", v[Settings.SATURATION] / 50f);
        uniform("uCon", 0.5f + v[Settings.CONTRAST] / 100f);
        uniform("uBright", (v[Settings.BRIGHTNESS] - 50) / 250f);
        uniform("uWarm", (v[Settings.WARMTH] - 50) / 400f);
        uniform("uVig", v[Settings.VIGNETTE] / 100f);
        uniform("uScan", v[Settings.SCANLINES] / 200f);
        uniform("uCompare", settings.compare ? 1f : 0f);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, quad);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        EGL14.eglSwapBuffers(egl, window);
    }
}
