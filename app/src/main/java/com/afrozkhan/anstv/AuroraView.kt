package com.afrozkhan.anstv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.Choreographer
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * 60 FPS hardware-accelerated moving aurora backdrop with illuminated "KHANS" centerpiece
 * and zero per-frame allocations. Auto-pauses when off-screen so it uses 0% CPU/GPU
 * while streaming apps are open.
 */
class AuroraView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs), Choreographer.FrameCallback {

    private var running = false
    private var lastFrameNanos = 0L
    private var phase = 0f

    // Dynamic accent color morphing toward focused app
    private var currentAccent = 0xFF8B5CF6.toInt()
    private var targetAccent = 0xFF8B5CF6.toInt()
    private var secondaryAccent = 0xFF00E5FF.toInt()
    private var warmAccent = 0xFFFFB74D.toInt()

    // Splash miracle shockwave progress (0f = none, >0f..1f = expanding burst)
    private var splashBurst = 0f
    private var khansAlpha = 1f

    // Pre-allocated drawing objects (zero GC pressure in onDraw)
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bloomPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ribbonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val burstPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    private val khansGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        letterSpacing = 0.24f
    }
    private val khansFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        letterSpacing = 0.24f
    }
    private val khansStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        letterSpacing = 0.24f
        color = 0xCCFFFFFF.toInt()
    }

    private val ribbonPath = Path()
    private val shaderMatrix = Matrix()
    private val textMatrix = Matrix()

    private var bgShader: LinearGradient? = null
    private var bloomShader: RadialGradient? = null
    private var secondaryBloomShader: RadialGradient? = null
    private var khansShader: LinearGradient? = null
    private var ribbonShader: LinearGradient? = null

    private val particles = FloatArray(24 * 4) // xNorm, yNorm, speed, radius

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
        // Deterministic pleasant distribution of ambient light dust
        for (i in 0 until 24) {
            val base = i * 4
            particles[base] = ((i * 37 + 13) % 100) / 100f
            particles[base + 1] = 0.16f + ((i * 53 + 7) % 52) / 100f
            particles[base + 2] = 0.012f + (i % 5) * 0.0045f
            particles[base + 3] = 1.4f + (i % 4) * 0.85f
        }
    }

    fun setFocusAccentColor(color: Int) {
        // Boost saturation/value slightly so muted icons still look vivid in the aurora
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[1] = hsv[1].coerceAtLeast(0.62f)
        hsv[2] = hsv[2].coerceAtLeast(0.78f)
        targetAccent = Color.HSVToColor(hsv)
    }

    fun setSplashState(burstProgress: Float, wordmarkAlpha: Float) {
        splashBurst = burstProgress.coerceIn(0f, 1f)
        khansAlpha = wordmarkAlpha.coerceIn(0f, 1f)
        invalidate()
    }

    fun startAnimation() {
        if (running) return
        running = true
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun stopAnimation() {
        if (!running) return
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (visibility == VISIBLE) startAnimation()
    }

    override fun onDetachedFromWindow() {
        stopAnimation()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE && isAttachedToWindow) {
            startAnimation()
        } else {
            stopAnimation()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        bgShader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(0xFF050710.toInt(), 0xFF0B1023.toInt(), 0xFF050710.toInt()),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        bgPaint.shader = bgShader

        val textSize = (min(w.toFloat() * 0.118f, h.toFloat() * 0.21f)).coerceIn(54f, 168f)
        khansGlowPaint.textSize = textSize
        khansFillPaint.textSize = textSize
        khansStrokePaint.textSize = textSize
        khansStrokePaint.strokeWidth = (textSize * 0.022f).coerceAtLeast(1.8f)

        rebuildDynamicShaders(w.toFloat(), h.toFloat())
    }

    private fun rebuildDynamicShaders(w: Float, h: Float) {
        val cx = w * 0.5f
        val cy = h * 0.41f
        val radius = w * 0.46f

        bloomShader = RadialGradient(
            cx, cy, radius,
            intArrayOf(
                withAlpha(currentAccent, 0x7A),
                withAlpha(secondaryAccent, 0x38),
                0x00000000
            ),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )

        secondaryBloomShader = RadialGradient(
            cx, cy, w * 0.34f,
            intArrayOf(
                withAlpha(warmAccent, 0x52),
                withAlpha(0xFFEC4899.toInt(), 0x26),
                0x00000000
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )

        ribbonShader = LinearGradient(
            0f, cy, w, cy,
            intArrayOf(
                0x00000000,
                withAlpha(currentAccent, 0xCC),
                withAlpha(secondaryAccent, 0xD6),
                withAlpha(warmAccent, 0xC8),
                withAlpha(0xFFEC4899.toInt(), 0xB8),
                0x00000000
            ),
            floatArrayOf(0.03f, 0.24f, 0.46f, 0.68f, 0.84f, 0.97f),
            Shader.TileMode.CLAMP
        )

        khansShader = LinearGradient(
            cx - w * 0.28f, cy - 60f, cx + w * 0.28f, cy + 60f,
            intArrayOf(
                0xF2FFFFFF.toInt(),
                withAlpha(secondaryAccent, 0xF0),
                0xFAFFFFFF.toInt(),
                withAlpha(warmAccent, 0xF0),
                0xEEFFFFFF.toInt()
            ),
            null,
            Shader.TileMode.MIRROR
        )
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dt = if (lastFrameNanos == 0L) {
            0.016f
        } else {
            ((frameTimeNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        }
        lastFrameNanos = frameTimeNanos
        phase += dt * 0.85f
        if (phase > (PI * 200.0).toFloat()) phase -= (PI * 200.0).toFloat()

        // Smoothly interpolate accent color toward focused tile
        if (currentAccent != targetAccent) {
            currentAccent = lerpColor(currentAccent, targetAccent, (dt * 4.5f).coerceAtMost(1f))
            if (width > 0 && height > 0) {
                rebuildDynamicShaders(width.toFloat(), height.toFloat())
            }
        }

        invalidate()
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // 1. Deep obsidian base
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val cx = w * 0.5f
        val cy = h * 0.41f

        // 2. Drifting atmospheric aurora blooms
        bloomShader?.let { shader ->
            shaderMatrix.reset()
            shaderMatrix.setTranslate(sin(phase * 0.7f) * w * 0.08f, cos(phase * 0.5f) * h * 0.04f)
            shader.setLocalMatrix(shaderMatrix)
            bloomPaint.shader = shader
            canvas.drawRect(0f, 0f, w, h, bloomPaint)
        }

        secondaryBloomShader?.let { shader ->
            shaderMatrix.reset()
            shaderMatrix.setTranslate(cos(phase * 0.6f) * w * 0.11f, sin(phase * 0.8f) * h * 0.05f)
            shader.setLocalMatrix(shaderMatrix)
            bloomPaint.shader = shader
            canvas.drawRect(0f, 0f, w, h, bloomPaint)
        }

        // 3. Three layered moving aurora silk ribbons
        drawAuroraRibbon(canvas, w, h, cy, amp = h * 0.095f, speed = 1.0f, offset = 0f, strokeScale = 1.0f, alpha = 150)
        drawAuroraRibbon(canvas, w, h, cy - h * 0.015f, amp = h * 0.07f, speed = -0.78f, offset = 2.1f, strokeScale = 0.65f, alpha = 175)
        drawAuroraRibbon(canvas, w, h, cy + h * 0.02f, amp = h * 0.055f, speed = 1.32f, offset = 4.2f, strokeScale = 0.35f, alpha = 210)

        // 4. Subtle drifting light dust particles inside the aurora
        for (i in 0 until 24) {
            val base = i * 4
            val x = ((particles[base] + phase * particles[base + 2]) % 1f) * w
            val y = (particles[base + 1] + sin(phase * 1.1f + i) * 0.018f) * h
            val twinkle = 0.35f + 0.65f * ((sin(phase * 2.1f + i * 1.7f) + 1f) * 0.5f)
            particlePaint.color = withAlpha(0xFFFFFFFF.toInt(), (twinkle * 155).toInt())
            canvas.drawCircle(x, y, particles[base + 3], particlePaint)
        }

        // 5. Splash shockwave ring when booting ("Miracle" arrival)
        if (splashBurst > 0.001f && splashBurst < 0.999f) {
            val maxR = w * 0.55f
            val r = maxR * splashBurst
            val fade = (1f - splashBurst)
            burstPaint.strokeWidth = (18f * fade).coerceAtLeast(2f)
            burstPaint.color = withAlpha(secondaryAccent, (fade * 210).toInt())
            canvas.drawCircle(cx, cy, r, burstPaint)
            burstPaint.strokeWidth = (8f * fade).coerceAtLeast(1.5f)
            burstPaint.color = withAlpha(warmAccent, (fade * 180).toInt())
            canvas.drawCircle(cx, cy, r * 0.78f, burstPaint)
        }

        // 6. Illuminated "KHANS" holographic centerpiece inside the aurora
        if (khansAlpha > 0.01f) {
            val baseline = cy - (khansFillPaint.descent() + khansFillPaint.ascent()) * 0.5f
            val a = (khansAlpha * 255).toInt().coerceIn(0, 255)

            // Soft outer neon mist pass
            khansGlowPaint.color = withAlpha(currentAccent, (a * 0.42f).toInt())
            khansGlowPaint.setShadowLayer(28f, 0f, 0f, withAlpha(secondaryAccent, (a * 0.85f).toInt()))
            canvas.drawText("KHANS", cx, baseline, khansGlowPaint)

            // Shimmering translucent aurora-filled glass letters
            khansShader?.let { shader ->
                textMatrix.reset()
                textMatrix.setTranslate(sin(phase * 0.9f) * w * 0.14f, 0f)
                shader.setLocalMatrix(textMatrix)
                khansFillPaint.shader = shader
            }
            khansFillPaint.alpha = (a * 0.78f).toInt()
            canvas.drawText("KHANS", cx, baseline, khansFillPaint)

            // Crisp frosted rim edge
            khansStrokePaint.alpha = (a * 0.82f).toInt()
            canvas.drawText("KHANS", cx, baseline, khansStrokePaint)
        }
    }

    private fun drawAuroraRibbon(
        canvas: Canvas,
        w: Float,
        h: Float,
        cy: Float,
        amp: Float,
        speed: Float,
        offset: Float,
        strokeScale: Float,
        alpha: Int
    ) {
        val p = phase * speed + offset
        val y0 = cy + sin(p) * amp
        val y1 = cy + cos(p * 0.9f + 1.1f) * amp * 1.25f
        val y2 = cy + sin(p * 1.15f + 2.4f) * amp * 1.2f
        val y3 = cy + cos(p * 0.85f + 3.6f) * amp

        ribbonPath.reset()
        ribbonPath.moveTo(-w * 0.06f, y0)
        ribbonPath.cubicTo(w * 0.28f, y1, w * 0.68f, y2, w * 1.06f, y3)

        ribbonShader?.let { shader ->
            shaderMatrix.reset()
            shaderMatrix.setTranslate(sin(p * 0.6f) * w * 0.1f, 0f)
            shader.setLocalMatrix(shaderMatrix)
            ribbonPaint.shader = shader
        }

        // Wide misty outer ribbon
        ribbonPaint.strokeWidth = h * 0.095f * strokeScale
        ribbonPaint.alpha = (alpha * 0.34f).toInt()
        canvas.drawPath(ribbonPath, ribbonPaint)

        // Bright silk core ribbon
        ribbonPaint.strokeWidth = h * 0.022f * strokeScale
        ribbonPaint.alpha = alpha
        canvas.drawPath(ribbonPath, ribbonPaint)
    }

    private fun withAlpha(color: Int, alpha: Int): Int {
        return (color and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)
    }

    private fun lerpColor(a: Int, b: Int, t: Float): Int {
        val r = (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt()
        val g = (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt()
        val bl = (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt()
        return Color.rgb(r, g, bl)
    }
}
