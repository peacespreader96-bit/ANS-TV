package com.afrozkhan.anstv

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Glossy tvOS / PS5 style rounded app banner card with spring focus lift,
 * luminous rim border, glass specular sheen, and D-pad long-press + Menu key support.
 */
class AppTileView(
    context: Context,
    val app: TvAppEntry,
    private val compact: Boolean = false,
    private val onFocused: (TvAppEntry) -> Unit,
    private val onLaunch: (TvAppEntry) -> Unit,
    private val onLongPressMenu: (TvAppEntry) -> Unit,
    private val onDpadDownFromTile: (() -> Boolean)? = null,
    private val onDpadUpFromTile: (() -> Boolean)? = null
) : LinearLayout(context) {

    private val density = context.resources.displayMetrics.density
    private val cardContainer: FrameLayout
    private val rimOverlay: View
    private val labelView: TextView

    private val focusedRimDrawable: GradientDrawable
    private val idleRimDrawable: GradientDrawable

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        isFocusable = true
        isFocusableInTouchMode = true
        isClickable = true
        isLongClickable = true
        clipChildren = false
        clipToPadding = false

        val tileW = dp(if (compact) 168 else 208)
        val tileH = dp(if (compact) 96 else 118)
        val cornerRadius = dp(if (compact) 14 else 18).toFloat()

        layoutParams = MarginLayoutParams(tileW, LayoutParams.WRAP_CONTENT).apply {
            val hMargin = dp(if (compact) 8 else 12)
            marginStart = hMargin
            marginEnd = hMargin
            topMargin = dp(if (compact) 10 else 16)
            bottomMargin = dp(10)
        }

        cardContainer = FrameLayout(context).apply {
            layoutParams = LayoutParams(tileW, tileH)
            elevation = dp(6).toFloat()
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, cornerRadius)
                }
            }
        }

        if (app.banner != null) {
            val bannerView = ImageView(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageDrawable(app.banner)
            }
            cardContainer.addView(bannerView)
        } else {
            val bgGrad = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    brighten(app.accentColor, 0.92f),
                    darken(app.accentColor, 0.30f)
                )
            ).apply { this.cornerRadius = cornerRadius }
            cardContainer.background = bgGrad

            val iconView = ImageView(context).apply {
                val iconSize = dp(if (compact) 46 else 58)
                layoutParams = FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageDrawable(app.icon)
            }
            cardContainer.addView(iconView)
        }

        val glassSheen = View(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                tileH / 2,
                Gravity.TOP
            )
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0x30FFFFFF, 0x08FFFFFF, 0x00FFFFFF)
            )
        }
        cardContainer.addView(glassSheen)

        idleRimDrawable = GradientDrawable().apply {
            this.cornerRadius = cornerRadius
            setColor(Color.TRANSPARENT)
            setStroke(dp(1), 0x33FFFFFF)
        }
        focusedRimDrawable = GradientDrawable().apply {
            this.cornerRadius = cornerRadius
            setColor(Color.TRANSPARENT)
            setStroke(dp(3), blendWithWhite(app.accentColor, 0.55f))
        }

        rimOverlay = View(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            background = idleRimDrawable
        }
        cardContainer.addView(rimOverlay)
        addView(cardContainer)

        labelView = TextView(context).apply {
            text = app.label
            textSize = if (compact) 12.5f else 13.5f
            setTextColor(0xB8E2E8F0.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(tileW, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            }
        }
        addView(labelView)

        setOnFocusChangeListener { _, hasFocus ->
            animateFocus(hasFocus)
            if (hasFocus) onFocused(app)
        }
        setOnClickListener { onLaunch(app) }
        setOnLongClickListener {
            onLongPressMenu(app)
            true
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> {
                onLongPressMenu(app)
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (onDpadDownFromTile?.invoke() == true) return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (onDpadUpFromTile?.invoke() == true) return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun animateFocus(focused: Boolean) {
        val scale = if (focused) (if (compact) 1.09f else 1.12f) else 1.0f
        val ty = if (focused) -dp(if (compact) 5 else 8).toFloat() else 0f
        val elev = if (focused) dp(24).toFloat() else dp(6).toFloat()

        animate().cancel()
        animate()
            .scaleX(scale)
            .scaleY(scale)
            .translationY(ty)
            .setDuration(if (focused) 185L else 135L)
            .setInterpolator(OvershootInterpolator(1.25f))
            .start()

        cardContainer.elevation = elev
        rimOverlay.background = if (focused) focusedRimDrawable else idleRimDrawable
        labelView.setTextColor(if (focused) Color.WHITE else 0xB8E2E8F0.toInt())
        labelView.typeface = Typeface.create(
            "sans-serif-medium",
            if (focused) Typeface.BOLD else Typeface.NORMAL
        )
    }

    private fun dp(value: Int): Int = (value * density).toInt()

    private fun brighten(color: Int, factor: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[1] = hsv[1].coerceAtLeast(0.55f)
        hsv[2] = (hsv[2] * 1.15f).coerceIn(0.45f, factor)
        return Color.HSVToColor(hsv)
    }

    private fun darken(color: Int, factor: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[2] = (hsv[2] * factor).coerceIn(0.12f, 0.42f)
        return Color.HSVToColor(hsv)
    }

    private fun blendWithWhite(color: Int, ratio: Float): Int {
        val r = (Color.red(color) + (255 - Color.red(color)) * ratio).toInt()
        val g = (Color.green(color) + (255 - Color.green(color)) * ratio).toInt()
        val b = (Color.blue(color) + (255 - Color.blue(color)) * ratio).toInt()
        return Color.rgb(r, g, b)
    }
}
