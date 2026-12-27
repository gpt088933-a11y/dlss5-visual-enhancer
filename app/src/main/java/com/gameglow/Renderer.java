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
            + "varying vec2 vUv;\n"
            + "void main() {\n"
            + "  vec2 uv = aPos * 0.5 + 0.5;\n"
            + "  vUv = uv;\n"
            + "  gl_Position = vec4(aPos, 0.0, 1.0);\n"
            + "}\n";

    private final String downscaleSource, upscaleSource, enhanceSource;
    private final HandlerThread thread = new HandlerThread("gameglow-gl");
    private final Handler gl;
    private final Settings settings;
    private final Surface output;

    private EGLDisplay egl;
    private EGLContext context;
    private EGLSurface window;
    private SurfaceTexture texture;
    private Surface input;
    private int downscale, upscale, enhance, direct, camera, current;
    private boolean drawPending;
    private final int[] low = new int[4], full = new int[4]; // texture, fbo, width, height
    private int outW, outH, inW = 1, inH = 1;
    private final float[] matrix = new float[16];
    private FloatBuffer quad;
    private boolean hasFrame;

    Renderer(String downscaler, String upscaler, String enhancer, Surface out, Settings s, int w, int h, Consumer<Surface> ready) {
        downscaleSource = downscaler;
        upscaleSource = upscaler;
        enhanceSource = enhancer;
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

    void redraw() {
        gl.post(() -> {
            if (hasFrame) draw();
        });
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

        downscale = link(downscaleSource);
        upscale = link(upscaleSource);
        enhance = link(enhanceSource);
        direct = link("#define EXTERNAL\n" + enhanceSource);
        // never wait for vsync inside the GL thread: waiting adds a frame of delay
        EGL14.eglSwapInterval(egl, 0);

        quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer();
        quad.put(new float[]{-1, -1, 1, -1, -1, 1, 1, 1}).position(0);

        camera = newTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES);
        for (int[] target : new int[][]{low, full}) {
            target[0] = newTexture(GLES20.GL_TEXTURE_2D);
            GLES20.glGenFramebuffers(1, target, 1);
        }

        texture = new SurfaceTexture(camera);
        texture.setOnFrameAvailableListener(t -> {
            texture.updateTexImage();
            texture.getTransformMatrix(matrix);
            hasFrame = true;
            // draw only the newest frame when several arrived while we were busy
            if (!drawPending) {
                drawPending = true;
                gl.post(() -> {
                    drawPending = false;
                    draw();
                });
            }
        }, gl);
        input = new Surface(texture);
    }

    private static int newTexture(int target) {
        int[] id = new int[1];
        GLES20.glGenTextures(1, id, 0);
        GLES20.glBindTexture(target, id[0]);
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        return id[0];
    }

    private static int link(String fragmentSource) {
        int program = GLES20.glCreateProgram();
        GLES20.glAttachShader(program, compile(GLES20.GL_VERTEX_SHADER, VERTEX));
        GLES20.glAttachShader(program, compile(GLES20.GL_FRAGMENT_SHADER, fragmentSource));
        GLES20.glBindAttribLocation(program, 0, "aPos");
        GLES20.glLinkProgram(program);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException(GLES20.glGetProgramInfoLog(program));
        return program;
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

    private static int location(int program, String name) {
        return GLES20.glGetUniformLocation(program, name);
    }

    private void uniform(String name, float value) {
        GLES20.glUniform1f(location(current, name), value);
    }

    private void quad() {
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, quad);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    /** Binds an off-screen target, reallocating it when the size changes. */
    private static void bind(int[] target, int w, int h) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target[1]);
        if (target[2] != w || target[3] != h) {
            target[2] = w;
            target[3] = h;
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, target[0]);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0,
                    GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                    GLES20.GL_TEXTURE_2D, target[0], 0);
        }
        GLES20.glViewport(0, 0, w, h);
    }

    private void draw() {
        int[] v = settings.v;
        float scale = Math.max(33, v[Settings.SCALE]) / 100f;
        int lowW = Math.round(inW * scale), lowH = Math.round(inH * scale);

        int[] surface = new int[2];
        EGL14.eglQuerySurface(egl, window, EGL14.EGL_WIDTH, surface, 0);
        EGL14.eglQuerySurface(egl, window, EGL14.EGL_HEIGHT, surface, 1);
        int width = surface[0], height = surface[1];

        if (v[Settings.SCALE] >= 100) {
            // fast path: one pass straight from the captured frame
            current = direct;
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
            GLES20.glUseProgram(direct);
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, camera);
            GLES20.glUniformMatrix4fv(location(direct, "uTex"), 1, false, matrix, 0);
            GLES20.glUniform2f(location(direct, "uStep"), 1f / width, 1f / height);
        } else {
            // pass 0: captured frame -> chosen render resolution
            bind(low, lowW, lowH);
            GLES20.glUseProgram(downscale);
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, camera);
            GLES20.glUniformMatrix4fv(location(downscale, "uTex"), 1, false, matrix, 0);
            GLES20.glUniform2f(location(downscale, "uStep"), 1f / lowW, 1f / lowH);
            quad();

            // pass 1: back up to the output resolution (FSR EASU or plain bilinear)
            bind(full, width, height);
            GLES20.glUseProgram(upscale);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, low[0]);
            GLES20.glUniform2f(location(upscale, "uInSize"), lowW, lowH);
            GLES20.glUniform1f(location(upscale, "uFsr"),
                    v[Settings.FSR] == 1 && lowW < width ? 1f : 0f);
            quad();

            current = enhance;
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
            GLES20.glUseProgram(enhance);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, full[0]);
            GLES20.glUniform2f(location(enhance, "uStep"), 1f / width, 1f / height);
        }
        GLES20.glViewport(0, 0, width, height);
        GLES20.glUniform2f(location(current, "uOutSize"), width, height);
        uniform("uSharp", v[Settings.SHARP] / 100f);
        uniform("uClarity", v[Settings.CLARITY] / 100f);
        uniform("uGlow", v[Settings.GLOW] / 100f);
        uniform("uSat", v[Settings.SATURATION] / 50f);
        uniform("uCon", 0.5f + v[Settings.CONTRAST] / 100f);
        uniform("uBright", (v[Settings.BRIGHTNESS] - 50) / 250f);
        uniform("uWarm", (v[Settings.WARMTH] - 50) / 400f);
        uniform("uVig", v[Settings.VIGNETTE] / 100f);
        uniform("uScan", v[Settings.SCANLINES] / 200f);
        uniform("uPixel", 1f + v[Settings.PIXEL] * 0.23f);
        uniform("uLevels", v[Settings.RETRO] == 0 ? 0f
                : Math.round(32f - v[Settings.RETRO] * 0.29f));
        uniform("uCompare", settings.compare ? 1f : 0f);
        quad();
        EGL14.eglSwapBuffers(egl, window);
    }
}
