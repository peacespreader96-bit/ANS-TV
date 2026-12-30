package com.afrozkhan.anstv

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * All dark-glass D-pad dialogs:
 * 1. First-run / Settings Brand Renamer (Top-Left Brand, Center Aurora Name, Boot Greeting)
 * 2. Manage Home Apps (Show / Hide down to 1 single app)
 * 3. Per-App Rename dialog
 * 4. Local Media Picker (for custom .jpg/.png banners or .jpg/.mp4 wallpapers)
 */
object ManageDialogs {

    fun showBrandSetupDialog(
        context: Context,
        prefs: PrefsStore,
        isFirstRun: Boolean,
        onSaved: () -> Unit
    ) {
        val d = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.setCancelable(!isFirstRun)

        val root = glassCard(context, dp(26), dp(22))

        root.addView(TextView(context).apply {
            text = if (isFirstRun) "Personalize Your TV Launcher" else "Rename TV Brand & Glow"
            textSize = 20f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        })
        root.addView(TextView(context).apply {
            text = "Saved permanently — press Save to keep defaults or customize for anyone."
            textSize = 12.5f
            setTextColor(0xB3CBD5E1.toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4); bottomMargin = dp(16) }
        })

        val topInput = labeledInput(context, root, "Top-Left Wordmark", prefs.brandTopLeft, dp(10))
        val centerInput = labeledInput(context, root, "Aurora Center Glow Name", prefs.brandCenterAurora, dp(10))
        val greetingInput = labeledInput(context, root, "Boot Splash Greeting", prefs.splashGreeting, dp(16))

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        if (!isFirstRun) {
            btnRow.addView(actionPill(context, "Cancel", dp(12), accent = false) {
                dialog.dismiss()
            })
        }
        val saveBtn = actionPill(context, if (isFirstRun) "Save & Launch" else "Save Forever", dp(14), accent = true) {
            prefs.brandTopLeft = topInput.text.toString()
            prefs.brandCenterAurora = centerInput.text.toString()
            prefs.splashGreeting = greetingInput.text.toString()
            prefs.isBrandSetupDone = true
            dialog.dismiss()
            onSaved()
        }
        btnRow.addView(saveBtn)
        root.addView(btnRow)

        dialog.setContentView(root)
        dialog.show()
        dialog.window?.setLayout(dp(520), ViewGroup.LayoutParams.WRAP_CONTENT)
        saveBtn.requestFocus()
    }

    fun showRenameAppDialog(
        context: Context,
        app: TvAppEntry,
        store: AppStore,
        onSaved: () -> Unit
    ) {
        val d = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val root = glassCard(context, dp(24), dp(20))
        root.addView(TextView(context).apply {
            text = "Rename ${app.defaultLabel}"
            textSize = 18f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        })

        val input = labeledInput(context, root, "Display Name on Home", app.label, dp(16))

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        btnRow.addView(actionPill(context, "Reset Default", dp(10), accent = false) {
            store.renameApp(app.packageName, null)
            dialog.dismiss()
            onSaved()
        })
        val saveBtn = actionPill(context, "Save", dp(14), accent = true) {
            store.renameApp(app.packageName, input.text.toString())
            dialog.dismiss()
            onSaved()
        }
        btnRow.addView(saveBtn)
        root.addView(btnRow)

        dialog.setContentView(root)
        dialog.show()
        dialog.window?.setLayout(dp(460), ViewGroup.LayoutParams.WRAP_CONTENT)
        input.requestFocus()
    }

    fun showManageAppsDialog(
        context: Context,
        store: AppStore,
        onChanged: () -> Unit
    ) {
        val d = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val root = glassCard(context, dp(26), dp(22))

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
        titleCol.addView(TextView(context).apply {
            text = "Manage Home Dock"
            textSize = 20f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        })
        titleCol.addView(TextView(context).apply {
            text = "Keep 1 app or many on Home (hidden apps remain in Press-Down Drawer)"
            textSize = 12f
            setTextColor(0xB3CBD5E1.toInt())
        })
        headerRow.addView(titleCol)

        val listContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        fun rebuildRows() {
            listContainer.removeAllViews()
            val hidden = store.prefs.getHiddenPackages()
            for (entry in store.getCachedAllApps()) {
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

                row.addView(ImageView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(14) }
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setImageDrawable(entry.icon ?: entry.banner)
                })

                val textCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                textCol.addView(TextView(context).apply {
                    text = entry.label
                    textSize = 14.5f
                    setTextColor(Color.WHITE)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                textCol.addView(TextView(context).apply {
                    text = entry.packageName
                    textSize = 11f
                    setTextColor(0x8894A3B8.toInt())
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                row.addView(textCol)

                val badge = TextView(context).apply {
                    textSize = 12f
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    setPadding(dp(12), dp(5), dp(12), dp(5))
                }
                fun updateBadge() {
                    badge.text = if (isVisible) "ON HOME" else "DRAWER"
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
            layoutParams = LinearLayout.LayoutParams(dp(580), dp(360))
            isVerticalScrollBarEnabled = true
            addView(listContainer)
        }
        root.addView(scroll)

        rebuildRows()
        dialog.setContentView(root)
        dialog.show()
        dialog.window?.setLayout(dp(640), ViewGroup.LayoutParams.WRAP_CONTENT)
        if (listContainer.childCount > 0) listContainer.getChildAt(0).requestFocus() else doneBtn.requestFocus()
    }

    fun showLocalMediaPicker(
        context: Context,
        title: String,
        extensions: Set<String>,
        onPickSystemFile: () -> Unit,
        onPickedPath: (String) -> Unit
    ) {
        val files = QuickActions.scanLocalMediaFiles(extensions)
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add("Browse with Android File Picker..." to onPickSystemFile)
        if (files.isEmpty()) {
            items.add("(No local files found in Download / Pictures / Movies)" to {
                Toast.makeText(
                    context,
                    "Drop a .jpg/.png/.mp4 into TV Download folder or grant storage permission",
                    Toast.LENGTH_LONG
                ).show()
            })
        } else {
            for (f in files) {
                items.add("${f.parentFile?.name}/${f.name}" to { onPickedPath(f.absolutePath) })
            }
        }
        QuickActions.showGlassMenu(context, title, "Select from TV storage or system picker", items)
    }

    private fun glassCard(context: Context, padH: Int, padV: Int): LinearLayout {
        val d = context.resources.displayMetrics.density
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padH, padV, padH, padV)
            background = GradientDrawable().apply {
                cornerRadius = 20 * d
                setColor(0xF00B1020.toInt())
                setStroke((1 * d).toInt(), 0x44FFFFFF)
            }
        }
    }

    private fun labeledInput(
        context: Context,
        parent: LinearLayout,
        label: String,
        initial: String,
        bottomGap: Int
    ): EditText {
        val d = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()

        parent.addView(TextView(context).apply {
            text = label
            textSize = 12f
            setTextColor(0xCC93C5FD.toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(4) }
        })

        val et = EditText(context).apply {
            setText(initial)
            setSelection(initial.length)
            setTextColor(Color.WHITE)
            setHintTextColor(0x66FFFFFF)
            textSize = 15f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = bottomGap }
            fun applyFieldBg(focused: Boolean) {
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(0x1EFFFFFF)
                    setStroke(dp(if (focused) 2 else 1), if (focused) 0xFF38BDF8.toInt() else 0x44FFFFFF)
                }
            }
            applyFieldBg(false)
            setOnFocusChangeListener { _, hasFocus -> applyFieldBg(hasFocus) }
        }
        parent.addView(et)
        return et
    }

    private fun rowBg(radius: Float, focused: Boolean): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = radius
            setColor(if (focused) 0x3338BDF8 else 0x16FFFFFF)
            if (focused) setStroke(3, 0xFF38BDF8.toInt())
        }

    private fun actionPill(
        context: Context,
        label: String,
        padH: Int,
        accent: Boolean = false,
        onClick: () -> Unit
    ): TextView {
        val d = context.resources.displayMetrics.density
        val padV = (8 * d).toInt()
        val radius = 99 * d
        return TextView(context).apply {
            text = label
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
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
