package com.afrozkhan.anstv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.media.MediaPlayer
import android.net.Uri
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.view.Choreographer
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.min
import kotlin.math.sin

/**
 * Unified Backdrop Controller:
 * - Default mode: True OpenGL ES 2.0 GLSL fragment shader (liquid silk plasma + volumetric
 *   light rays + 4 theme palettes + dynamic focus-color morphing + splash shockwave + idle calm).
 * - Custom Wallpaper mode: Hardware-scaled local JPG/PNG photo or muted looping MP4 video
 *   with a soft atmospheric tint veil (zero SurfaceView Z-order glitches on Redmi TV GPUs).
 * - Top overlay: Shimmering holographic centerpiece wordmark (default "KHANS", renamable).
 */
class AuroraBackdropContainer @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    private val glView: AuroraGlView
    private val photoView: ImageView
    private val videoView: TextureView
    private val backdropVeil: View
    private val wordmarkView: HolographicWordmarkView

    private var mediaPlayer: MediaPlayer? = null
    private var videoSurface: Surface? = null
    private var currentMode: WallpaperMode = WallpaperMode.SHADER
    private var currentVideoSource: String = ""
    private var loadedPhotoBitmap: Bitmap? = null

    init {
        setBackgroundColor(0xFF050710.toInt())

        glView = AuroraGlView(context).apply {
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        addView(glView)

        photoView = ImageView(context).apply {
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
        }
        addView(photoView)

        videoView = TextureView(context).apply {
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            visibility = View.GONE
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                    videoSurface?.release()
                    videoSurface = Surface(st)
                    startVideoPlaybackIfNeeded()
                }

                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {}

                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                    releaseVideoPlayer()
                    videoSurface?.release()
                    videoSurface = null
                    return true
                }

                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            }
        }
        addView(videoView)

        // Subtle atmospheric gradient scrim so custom wallpapers never wash out tiles or KHANS
        backdropVeil = View(context).apply {
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(0x5A060814)
            visibility = View.GONE
        }
        addView(backdropVeil)

        wordmarkView = HolographicWordmarkView(context).apply {
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        }
        addView(wordmarkView)
    }

    fun applyBranding(centerText: String) {
        wordmarkView.setWordmark(centerText)
    }

    fun applyTheme(theme: AuroraTheme) {
        glView.setTheme(theme)
        wordmarkView.setThemeColors(theme.primaryColor, theme.secondaryColor, theme.warmColor)
    }

    fun setFocusAccentColor(color: Int) {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[1] = hsv[1].coerceAtLeast(0.62f)
        hsv[2] = hsv[2].coerceAtLeast(0.78f)
        val vivid = Color.HSVToColor(hsv)
        glView.setFocusAccent(vivid)
        wordmarkView.setFocusAccent(vivid)
    }

    fun setSplashState(burstProgress: Float, wordmarkAlpha: Float) {
        glView.setBurst(burstProgress)
        wordmarkView.setWordmarkAlpha(wordmarkAlpha)
    }

    fun setIdleMode(idle: Boolean) {
        glView.setIdleMode(idle)
        wordmarkView.setIdleMode(idle)
    }

    fun applyWallpaper(mode: WallpaperMode, source: String) {
        currentMode = mode
        currentVideoSource = if (mode == WallpaperMode.VIDEO) source else ""

        when (mode) {
            WallpaperMode.SHADER -> {
                releaseVideoPlayer()
                clearPhotoBitmap()
                photoView.visibility = View.GONE
                videoView.visibility = View.GONE
                backdropVeil.visibility = View.GONE
                glView.visibility = View.VISIBLE
                glView.onResume()
            }
            WallpaperMode.IMAGE -> {
                releaseVideoPlayer()
                glView.onPause()
                glView.visibility = View.GONE
                videoView.visibility = View.GONE
                val bmp = decodeScaledBitmap(source, 1920, 1080)
                if (bmp != null) {
                    clearPhotoBitmap()
                    loadedPhotoBitmap = bmp
                    photoView.setImageBitmap(bmp)
                    photoView.visibility = View.VISIBLE
                    backdropVeil.visibility = View.VISIBLE
                } else {
                    // Fallback gracefully to shader if image file was deleted
                    applyWallpaper(WallpaperMode.SHADER, "")
                }
            }
            WallpaperMode.VIDEO -> {
                clearPhotoBitmap()
                glView.onPause()
                glView.visibility = View.GONE
                photoView.visibility = View.GONE
                videoView.visibility = View.VISIBLE
                backdropVeil.visibility = View.VISIBLE
                startVideoPlaybackIfNeeded()
            }
        }
    }

    fun onHostResume() {
        if (currentMode == WallpaperMode.SHADER) {
            glView.onResume()
        } else if (currentMode == WallpaperMode.VIDEO) {
            mediaPlayer?.let { mp ->
                if (!mp.isPlaying) runCatching { mp.start() }
            } ?: startVideoPlaybackIfNeeded()
        }
        wordmarkView.startShimmer()
    }

    fun onHostPause() {
        glView.onPause()
        mediaPlayer?.let { mp ->
            if (mp.isPlaying) runCatching { mp.pause() }
        }
        wordmarkView.stopShimmer()
    }

    fun onHostDestroy() {
        wordmarkView.stopShimmer()
        releaseVideoPlayer()
        clearPhotoBitmap()
    }

    private fun startVideoPlaybackIfNeeded() {
        if (currentMode != WallpaperMode.VIDEO || currentVideoSource.isBlank()) return
        val surf = videoSurface ?: return
        releaseVideoPlayer()
        runCatching {
            val mp = MediaPlayer()
            if (currentVideoSource.startsWith("content://") || currentVideoSource.startsWith("file://")) {
                mp.setDataSource(context, Uri.parse(currentVideoSource))
            } else {
                mp.setDataSource(currentVideoSource)
            }
            mp.setSurface(surf)
            mp.isLooping = true
            mp.setVolume(0f, 0f)
            mp.setOnPreparedListener { it.start() }
            mp.setOnErrorListener { _, _, _ ->
                post { applyWallpaper(WallpaperMode.SHADER, "") }
                true
            }
            mp.prepareAsync()
            mediaPlayer = mp
        }.onFailure {
            applyWallpaper(WallpaperMode.SHADER, "")
        }
    }

    private fun releaseVideoPlayer() {
        mediaPlayer?.let { mp ->
            runCatching {
                mp.stop()
                mp.release()
            }
        }
        mediaPlayer = null
    }

    private fun clearPhotoBitmap() {
        photoView.setImageDrawable(null)
        loadedPhotoBitmap?.let { if (!it.isRecycled) it.recycle() }
        loadedPhotoBitmap = null
    }

    private fun decodeScaledBitmap(source: String, maxW: Int, maxH: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStream(source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / sample > maxW || bounds.outHeight / sample > maxH) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            openStream(source)?.use { BitmapFactory.decodeStream(it, null, opts) }
        }.getOrNull()
    }

    private fun openStream(source: String) =
        if (source.startsWith("content://") || source.startsWith("file://")) {
            context.contentResolver.openInputStream(Uri.parse(source))
        } else {
            val f = File(source)
            if (f.exists()) f.inputStream() else null
        }
}

/**
 * Pure OpenGL ES 2.0 GLSL Fragment Shader rendering liquid silk aurora plasma,
 * volumetric light rays, focus-color morphing, and miracle boot shockwaves at 60 FPS.
 */
private class AuroraGlView(context: Context) : GLSurfaceView(context) {

    private val renderer = AuroraShaderRenderer()

    init {
        setEGLContextClientVersion(2)
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    fun setTheme(theme: AuroraTheme) {
        renderer.setTheme(theme)
    }

    fun setFocusAccent(color: Int) {
        renderer.setFocusAccent(color)
    }

    fun setBurst(burst: Float) {
        renderer.burst = burst.coerceIn(0f, 1f)
    }

    fun setIdleMode(idle: Boolean) {
        renderer.idleTarget = if (idle) 1f else 0f
    }
}

private class AuroraShaderRenderer : GLSurfaceView.Renderer {

    private var program = 0
    private var posHandle = 0
    private var uTime = 0
    private var uRes = 0
    private var uColA = 0
    private var uColB = 0
    private var uColC = 0
    private var uBurst = 0
    private var uIdle = 0

    private var width = 1280f
    private var height = 720f
    private var startTimeNs = System.nanoTime()

    @Volatile var burst = 0f
    @Volatile var idleTarget = 0f
    private var idleCurrent = 0f

    // Smoothly interpolated RGB floats (0..1)
    private val curA = floatArrayOf(0.55f, 0.36f, 0.96f)
    private val tgtA = floatArrayOf(0.55f, 0.36f, 0.96f)
    private val curB = floatArrayOf(0.0f, 0.90f, 1.0f)
    private val tgtB = floatArrayOf(0.0f, 0.90f, 1.0f)
    private val curC = floatArrayOf(1.0f, 0.72f, 0.30f)
    private val tgtC = floatArrayOf(1.0f, 0.72f, 0.30f)

    private val quadBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
            position(0)
        }

    fun setTheme(theme: AuroraTheme) {
        writeRgb(tgtA, theme.primaryColor)
        writeRgb(tgtB, theme.secondaryColor)
        writeRgb(tgtC, theme.warmColor)
    }

    fun setFocusAccent(color: Int) {
        writeRgb(tgtA, color)
    }

    private fun writeRgb(dst: FloatArray, color: Int) {
        dst[0] = Color.red(color) / 255f
        dst[1] = Color.green(color) / 255f
        dst[2] = Color.blue(color) / 255f
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.02f, 0.03f, 0.065f, 1f)
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        program = GLES20.glCreateProgram().also { p ->
            GLES20.glAttachShader(p, vs)
            GLES20.glAttachShader(p, fs)
            GLES20.glLinkProgram(p)
        }
        posHandle = GLES20.glGetAttribLocation(program, "aPos")
        uTime = GLES20.glGetUniformLocation(program, "uTime")
        uRes = GLES20.glGetUniformLocation(program, "uRes")
        uColA = GLES20.glGetUniformLocation(program, "uColA")
        uColB = GLES20.glGetUniformLocation(program, "uColB")
        uColC = GLES20.glGetUniformLocation(program, "uColC")
        uBurst = GLES20.glGetUniformLocation(program, "uBurst")
        uIdle = GLES20.glGetUniformLocation(program, "uIdle")
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = w.coerceAtLeast(1).toFloat()
        height = h.coerceAtLeast(1).toFloat()
        GLES20.glViewport(0, 0, w, h)
    }

    override fun onDrawFrame(gl: GL10?) {
        val elapsedSec = ((System.nanoTime() - startTimeNs) / 1_000_000_000.0).toFloat() % 10000f

        for (i in 0..2) {
            curA[i] += (tgtA[i] - curA[i]) * 0.06f
            curB[i] += (tgtB[i] - curB[i]) * 0.06f
            curC[i] += (tgtC[i] - curC[i]) * 0.06f
        }
        idleCurrent += (idleTarget - idleCurrent) * 0.04f

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)

        GLES20.glUniform1f(uTime, elapsedSec)
        GLES20.glUniform2f(uRes, width, height)
        GLES20.glUniform3f(uColA, curA[0], curA[1], curA[2])
        GLES20.glUniform3f(uColB, curB[0], curB[1], curB[2])
        GLES20.glUniform3f(uColC, curC[0], curC[1], curC[2])
        GLES20.glUniform1f(uBurst, burst)
        GLES20.glUniform1f(uIdle, idleCurrent)

        GLES20.glEnableVertexAttribArray(posHandle)
        GLES20.glVertexAttribPointer(posHandle, 2, GLES20.GL_FLOAT, false, 0, quadBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(posHandle)
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        return shader
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec2 aPos;
            void main() {
                gl_Position = vec4(aPos, 0.0, 1.0);
            }
        """

        // Silky multi-octave liquid plasma aurora + volumetric rays + miracle shockwave
        private const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform float uTime;
            uniform vec2 uRes;
            uniform vec3 uColA;
            uniform vec3 uColB;
            uniform vec3 uColC;
            uniform float uBurst;
            uniform float uIdle;

            float wave(vec2 p, float t, float freq, float amp) {
                return sin(p.x * freq + t) * amp + cos(p.x * (freq * 0.55) - t * 0.72) * (amp * 0.6);
            }

            void main() {
                vec2 uv = gl_FragCoord.xy / uRes;
                vec2 p = (gl_FragCoord.xy - 0.5 * uRes) / uRes.y;
                float t = uTime * mix(0.62, 0.28, uIdle);

                // Deep obsidian-midnight base
                vec3 base = mix(vec3(0.018, 0.025, 0.060), vec3(0.042, 0.056, 0.130), smoothstep(0.0, 0.75, uv.y));
                vec3 col = base;

                // Focus point slightly above center (behind KHANS)
                vec2 center = vec2(p.x, p.y - 0.09);

                // 3 layered silky plasma ribbons
                float y1 = center.y + wave(center, t * 1.05, 2.6, 0.14);
                float r1 = exp(-abs(y1) * 7.5) * (0.62 + 0.38 * sin(center.x * 2.1 + t));

                float y2 = center.y + wave(center + vec2(0.4, 0.02), -t * 0.82, 3.4, 0.11);
                float r2 = exp(-abs(y2) * 10.5) * (0.58 + 0.42 * cos(center.x * 2.7 - t * 1.1));

                float y3 = center.y + wave(center - vec2(0.3, 0.03), t * 1.35, 4.5, 0.08);
                float r3 = exp(-abs(y3) * 15.0) * 0.65;

                // Volumetric diagonal light rays
                float rayAngle = center.x * 3.8 + center.y * 1.4;
                float rays = pow(0.5 + 0.5 * sin(rayAngle * 2.2 - t * 0.6), 4.0) * exp(-length(center) * 1.85);

                // Soft central radial glow
                float coreGlow = exp(-dot(center, center) * 3.6);

                col += uColA * (r1 * 0.62 + coreGlow * 0.36);
                col += uColB * (r2 * 0.58 + rays * 0.34);
                col += uColC * (r3 * 0.44 + r1 * r2 * 0.55);

                // Subtle bottom reflection splash from the focused app dock
                float dockGlow = exp(-pow(p.x * 1.9, 2.0) - pow((uv.y - 0.14) * 5.2, 2.0));
                col += mix(uColA, uColB, 0.35) * dockGlow * mix(0.38, 0.06, uIdle);

                // Boot / wake Miracle Shockwave ring
                if (uBurst > 0.001 && uBurst < 0.999) {
                    float dist = length(center);
                    float ring = exp(-pow((dist - uBurst * 0.95) * 18.0, 2.0)) * (1.0 - uBurst);
                    float inner = exp(-pow((dist - uBurst * 0.70) * 24.0, 2.0)) * (1.0 - uBurst);
                    col += uColB * ring * 1.35 + uColC * inner * 1.1;
                }

                // Calm dimming in idle screensaver mode
                col *= mix(1.0, 0.68, uIdle);

                // Subtle filmic vignette
                float vig = 1.0 - smoothstep(0.55, 1.38, length(p));
                col *= mix(0.62, 1.0, vig);

                gl_FragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
            }
        """
    }
}

/**
 * Illuminated holographic centerpiece wordmark (default "KHANS", renamable)
 * floating seamlessly inside the moving aurora.
 */
private class HolographicWordmarkView(context: Context) : View(context), Choreographer.FrameCallback {

    private var wordmark = PrefsStore.DEFAULT_BRAND_CENTER
    private var wordmarkAlpha = 1f
    private var idleMode = false
    private var running = false
    private var phase = 0f
    private var lastNanos = 0L

    private var accentColor = 0xFF8B5CF6.toInt()
    private var secondaryColor = 0xFF00E5FF.toInt()
    private var warmColor = 0xFFFFB74D.toInt()

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        letterSpacing = 0.24f
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        letterSpacing = 0.24f
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        letterSpacing = 0.24f
        color = 0xD4FFFFFF.toInt()
    }

    private val matrix = Matrix()
    private var shader: LinearGradient? = null

    fun setWordmark(text: String) {
        wordmark = text.trim().ifBlank { PrefsStore.DEFAULT_BRAND_CENTER }.uppercase()
        recalcSize(width, height)
        invalidate()
    }

    fun setThemeColors(primary: Int, secondary: Int, warm: Int) {
        accentColor = primary
        secondaryColor = secondary
        warmColor = warm
        rebuildShader(width.toFloat(), height.toFloat())
        invalidate()
    }

    fun setFocusAccent(color: Int) {
        accentColor = color
        invalidate()
    }

    fun setWordmarkAlpha(alpha: Float) {
        wordmarkAlpha = alpha.coerceIn(0f, 1f)
        invalidate()
    }

    fun setIdleMode(idle: Boolean) {
        idleMode = idle
        invalidate()
    }

    fun startShimmer() {
        if (running) return
        running = true
        lastNanos = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun stopShimmer() {
        if (!running) return
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        recalcSize(w, h)
        rebuildShader(w.toFloat(), h.toFloat())
    }

    private fun recalcSize(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val lenScale = if (wordmark.length <= 6) 1.0f else (6f / wordmark.length).coerceAtLeast(0.55f)
        val ts = (min(w * 0.118f, h * 0.21f) * lenScale).coerceIn(42f, 168f)
        glowPaint.textSize = ts
        fillPaint.textSize = ts
        strokePaint.textSize = ts
        strokePaint.strokeWidth = (ts * 0.022f).coerceAtLeast(1.6f)
    }

    private fun rebuildShader(w: Float, h: Float) {
        if (w <= 0f || h <= 0f) return
        val cx = w * 0.5f
        val cy = h * 0.41f
        shader = LinearGradient(
            cx - w * 0.28f, cy - 60f, cx + w * 0.28f, cy + 60f,
            intArrayOf(
                0xF2FFFFFF.toInt(),
                withAlpha(secondaryColor, 0xF0),
                0xFAFFFFFF.toInt(),
                withAlpha(warmColor, 0xF0),
                0xEEFFFFFF.toInt()
            ),
            null,
            Shader.TileMode.MIRROR
        )
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dt = if (lastNanos == 0L) 0.016f else ((frameTimeNanos - lastNanos) / 1e9f).coerceIn(0.001f, 0.05f)
        lastNanos = frameTimeNanos
        phase += dt * if (idleMode) 0.4f else 0.9f
        invalidate()
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDraw(canvas: Canvas) {
        if (wordmarkAlpha <= 0.01f || width <= 0 || height <= 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w * 0.5f
        val cy = h * if (idleMode) 0.46f else 0.41f
        val baseline = cy - (fillPaint.descent() + fillPaint.ascent()) * 0.5f
        val a = (wordmarkAlpha * if (idleMode) 0.85f else 1.0f * 255f).toInt().coerceIn(0, 255)

        glowPaint.color = withAlpha(accentColor, (a * 0.40f).toInt())
        glowPaint.setShadowLayer(30f, 0f, 0f, withAlpha(secondaryColor, (a * 0.85f).toInt()))
        canvas.drawText(wordmark, cx, baseline, glowPaint)

        shader?.let { s ->
            matrix.reset()
            matrix.setTranslate(sin(phase) * w * 0.14f, 0f)
            s.setLocalMatrix(matrix)
            fillPaint.shader = s
        }
        fillPaint.alpha = (a * 0.78f).toInt()
        canvas.drawText(wordmark, cx, baseline, fillPaint)

        strokePaint.alpha = (a * 0.82f).toInt()
        canvas.drawText(wordmark, cx, baseline, strokePaint)
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)
}
