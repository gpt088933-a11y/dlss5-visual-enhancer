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

    private final String upscaleSource, enhanceSource;
    private final HandlerThread thread = new HandlerThread("gameglow-gl");
    private final Handler gl;
    private final Settings settings;
    private final Surface output;

    private EGLDisplay egl;
    private EGLContext context;
    private EGLSurface window;
    private SurfaceTexture texture;
    private Surface input;
    private int upscale, enhance, camera, middle, framebuffer, middleW, middleH;
    private int outW, outH, inW = 1, inH = 1;
    private final float[] matrix = new float[16];
    private FloatBuffer quad;
    private boolean hasFrame;

    Renderer(String upscaler, String enhancer, Surface out, Settings s, int w, int h, Consumer<Surface> ready) {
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

        upscale = link(upscaleSource);
        enhance = link(enhanceSource);

        quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer();
        quad.put(new float[]{-1, -1, 1, -1, -1, 1, 1, 1}).position(0);

        camera = newTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES);
        middle = newTexture(GLES20.GL_TEXTURE_2D);
        int[] fb = new int[1];
        GLES20.glGenFramebuffers(1, fb, 0);
        framebuffer = fb[0];

        texture = new SurfaceTexture(camera);
        texture.setOnFrameAvailableListener(t -> {
            texture.updateTexImage();
            texture.getTransformMatrix(matrix);
            hasFrame = true;
            draw();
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
        GLES20.glUniform1f(location(enhance, name), value);
    }

    private void quad() {
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, quad);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    private void draw() {
        int[] v = settings.v;
        if (middleW != outW || middleH != outH) {
            middleW = outW;
            middleH = outH;
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, middle);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, outW, outH, 0,
                    GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer);
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                    GLES20.GL_TEXTURE_2D, middle, 0);
        }
        GLES20.glViewport(0, 0, outW, outH);

        // pass 1: captured frame -> full resolution (FSR EASU or plain bilinear)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer);
        GLES20.glUseProgram(upscale);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, camera);
        GLES20.glUniformMatrix4fv(location(upscale, "uTex"), 1, false, matrix, 0);
        GLES20.glUniform2f(location(upscale, "uInSize"), inW, inH);
        GLES20.glUniform1f(location(upscale, "uFsr"),
                v[Settings.FSR] == 1 && inW < outW ? 1f : 0f);
        quad();

        // pass 2: sharpening and looks
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        GLES20.glUseProgram(enhance);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, middle);
        GLES20.glUniform2f(location(enhance, "uStep"), 1f / outW, 1f / outH);
        GLES20.glUniform2f(location(enhance, "uOutSize"), outW, outH);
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
