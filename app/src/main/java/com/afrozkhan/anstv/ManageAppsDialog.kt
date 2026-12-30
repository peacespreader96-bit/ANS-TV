package com.afrozkhan.anstv

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Clean dark-glass D-pad overlay to add/remove any app from the ANS Home dock.
 * Works seamlessly whether you keep 1 app or 30.
 */
object ManageAppsDialog {

    fun show(
        context: Context,
        store: AppStore,
        onChanged: () -> Unit
    ) {
        val d = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(26), dp(22), dp(26), dp(22))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(0xEE0C1122.toInt())
                setStroke(dp(1), 0x44FFFFFF)
            }
        }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }

        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val title = TextView(context).apply {
            text = "Manage Home Apps"
            textSize = 20f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        val subtitle = TextView(context).apply {
            text = "Toggle apps ON/OFF — keep as few as 1 app on Home"
            textSize = 12.5f
            setTextColor(0xB3CBD5E1.toInt())
        }
        titleCol.addView(title)
        titleCol.addView(subtitle)
        headerRow.addView(titleCol)

        val listContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        fun rebuildRows() {
            listContainer.removeAllViews()
            val hidden = store.getHiddenPackages()
            val allApps = store.getCachedAllApps()

            for (entry in allApps) {
                var isVisible = entry.packageName !in hidden

                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isFocusable = true
                    isFocusableInTouchMode = true
                    isClickable = true
                    setPadding(dp(14), dp(10), dp(14), dp(10))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                    background = rowBg(dp(12).toFloat(), focused = false)
                }

                val iconView = ImageView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply {
                        marginEnd = dp(14)
                    }
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setImageDrawable(entry.icon ?: entry.banner)
                }
                row.addView(iconView)

                val textCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                val nameTv = TextView(context).apply {
                    text = entry.label
                    textSize = 14.5f
                    setTextColor(Color.WHITE)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                val pkgTv = TextView(context).apply {
                    text = entry.packageName
                    textSize = 11f
                    setTextColor(0x8894A3B8.toInt())
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                textCol.addView(nameTv)
                textCol.addView(pkgTv)
                row.addView(textCol)

                val badge = TextView(context).apply {
                    textSize = 12f
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    setPadding(dp(12), dp(5), dp(12), dp(5))
                }
                fun updateBadge() {
                    badge.text = if (isVisible) "SHOWN" else "HIDDEN"
                    badge.setTextColor(if (isVisible) 0xFF06131A.toInt() else 0xAA94A3B8.toInt())
                    badge.background = GradientDrawable().apply {
                        cornerRadius = dp(99).toFloat()
                        setColor(if (isVisible) 0xFF38BDF8.toInt() else 0x26FFFFFF)
                    }
                }
                updateBadge()
                row.addView(badge)

                row.setOnFocusChangeListener { _, hasFocus ->
                    row.background = rowBg(dp(12).toFloat(), focused = hasFocus)
                }
                row.setOnClickListener {
                    isVisible = !isVisible
                    store.setHiddenState(entry.packageName, !isVisible)
                    updateBadge()
                    onChanged()
                }
                listContainer.addView(row)
            }
        }

        val showAllBtn = actionPill(context, "Show All", dp(10)) {
            store.showAllApps()
            rebuildRows()
            onChanged()
        }
        val doneBtn = actionPill(context, "Done", dp(10), accent = true) {
            dialog.dismiss()
        }
        headerRow.addView(showAllBtn)
        headerRow.addView(doneBtn)
        root.addView(headerRow)

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                dp(580),
                dp(360)
            )
            isVerticalScrollBarEnabled = true
            addView(listContainer)
        }
        root.addView(scroll)

        rebuildRows()
        dialog.setContentView(root)
        dialog.show()
        dialog.window?.setLayout(dp(640), ViewGroup.LayoutParams.WRAP_CONTENT)
        if (listContainer.childCount > 0) {
            listContainer.getChildAt(0).requestFocus()
        } else {
            doneBtn.requestFocus()
        }
    }

    private fun rowBg(radius: Float, focused: Boolean): GradientDrawable {
        return GradientDrawable().apply {
            cornerRadius = radius
            setColor(if (focused) 0x3338BDF8 else 0x16FFFFFF)
            if (focused) setStroke(3, 0xFF38BDF8.toInt())
        }
    }

    private fun actionPill(
        context: Context,
        label: String,
        padH: Int,
        accent: Boolean = false,
        onClick: () -> Unit
    ): TextView {
        val d = context.resources.displayMetrics.density
        val padV = (7 * d).toInt()
        val radius = 99 * d
        return TextView(context).apply {
            text = label
            textSize = 12.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(if (accent) 0xFF06131A.toInt() else Color.WHITE)
            setPadding(padH + (4 * d).toInt(), padV, padH + (4 * d).toInt(), padV)
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = (8 * d).toInt() }
            fun applyBg(focused: Boolean) {
                background = GradientDrawable().apply {
                    cornerRadius = radius
                    setColor(
                        when {
                            focused -> 0xFF38BDF8.toInt()
                            accent -> 0xFFE2E8F0.toInt()
                            else -> 0x26FFFFFF
                        }
                    )
                    if (focused) setStroke(3, Color.WHITE)
                }
                setTextColor(if (focused || accent) 0xFF06131A.toInt() else Color.WHITE)
            }
            applyBg(false)
            setOnFocusChangeListener { _, hasFocus -> applyBg(hasFocus) }
            setOnClickListener { onClick() }
        }
    }
}
