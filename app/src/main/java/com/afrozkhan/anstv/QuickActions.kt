package com.afrozkhan.anstv

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Handles TV Wi-Fi status/toggle, System Settings, App Info, and clean D-pad glass menus.
 */
object QuickActions {

    fun isWifiConnected(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    @Suppress("DEPRECATION")
    fun toggleOrOpenWifi(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wm != null) {
                val next = !wm.isWifiEnabled
                if (runCatching { wm.setWifiEnabled(next) }.getOrDefault(false)) {
                    Toast.makeText(
                        context,
                        if (next) "Wi-Fi Turning ON" else "Wi-Fi Turning OFF",
                        Toast.LENGTH_SHORT
                    ).show()
                    return
                }
            }
        }
        // Android 10+ (Redmi TV Android TV 10/11): open native Wi-Fi settings panel immediately
        val candidates = listOf(
            Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY),
            Intent(Settings.ACTION_WIFI_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent); true }.getOrDefault(false)) {
                return
            }
        }
    }

    fun openTvSettings(context: Context) {
        val intent = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun openAppInfo(context: Context, packageName: String) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun showGlassMenu(
        context: Context,
        title: String,
        items: List<Pair<String, () -> Unit>>
    ) {
        val d = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(18))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(0xEE0C1122.toInt())
                setStroke(dp(1), 0x44FFFFFF)
            }
        }

        val header = TextView(context).apply {
            text = title
            textSize = 17f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        container.addView(header)

        var firstButton: TextView? = null
        for ((label, action) in items) {
            val btn = TextView(context).apply {
                text = label
                textSize = 14.5f
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(11), dp(16), dp(11))
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                layoutParams = LinearLayout.LayoutParams(
                    dp(320),
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }

                fun style(focused: Boolean) {
                    setTextColor(if (focused) 0xFF06131A.toInt() else Color.WHITE)
                    typeface = Typeface.create(
                        "sans-serif-medium",
                        if (focused) Typeface.BOLD else Typeface.NORMAL
                    )
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(if (focused) 0xFF38BDF8.toInt() else 0x1AFFFFFF)
                        if (focused) setStroke(3, Color.WHITE)
                    }
                }
                style(false)
                setOnFocusChangeListener { _, hasFocus -> style(hasFocus) }
                setOnClickListener {
                    dialog.dismiss()
                    action()
                }
            }
            if (firstButton == null) firstButton = btn
            container.addView(btn)
        }

        dialog.setContentView(container)
        dialog.show()
        firstButton?.requestFocus()
    }
}
