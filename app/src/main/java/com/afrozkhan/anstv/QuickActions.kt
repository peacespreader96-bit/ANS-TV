package com.afrozkhan.anstv

import android.app.ActivityManager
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
import android.os.Environment
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.Locale

/**
 * TV system helpers: Wi-Fi toggle/panel, live RAM + Wi-Fi Mbps stats,
 * dark-glass D-pad menus, and local media file scanner (fallback when TV lacks DocumentsUI).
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
    fun readSystemStats(context: Context): String {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val ramPart = if (am != null) {
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            val freeMb = mi.availMem / (1024L * 1024L)
            if (freeMb >= 1024L) {
                String.format(Locale.US, "%.1f GB FREE", freeMb / 1024.0)
            } else {
                "$freeMb MB FREE"
            }
        } else {
            "RAM --"
        }

        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val linkMbps = runCatching { wm?.connectionInfo?.linkSpeed ?: -1 }.getOrDefault(-1)
        val wifiPart = if (isWifiConnected(context) && linkMbps > 0) {
            "$linkMbps Mbps"
        } else if (isWifiConnected(context)) {
            "Wi-Fi ON"
        } else {
            "OFFLINE"
        }

        return "$ramPart  ·  $wifiPart"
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
        val candidates = listOf(
            Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY),
            Intent(Settings.ACTION_WIFI_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent); true }.getOrDefault(false)) return
        }
    }

    fun openTvSettings(context: Context) {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun openAppInfo(context: Context, packageName: String) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    /**
     * Scans standard TV storage folders (Download, Pictures, Movies, DCIM) for local
     * images or videos so users on Redmi TVs without DocumentsUI can still pick media effortlessly.
     */
    fun scanLocalMediaFiles(extensions: Set<String>): List<File> {
        val root = Environment.getExternalStorageDirectory() ?: return emptyList()
        val folders = listOf("Download", "Pictures", "Movies", "DCIM", "Wallpapers")
        val results = ArrayList<File>()
        for (name in folders) {
            val dir = File(root, name)
            if (!dir.exists() || !dir.isDirectory) continue
            val files = dir.listFiles() ?: continue
            for (f in files) {
                if (f.isFile) {
                    val ext = f.extension.lowercase(Locale.US)
                    if (ext in extensions) results.add(f)
                }
            }
        }
        return results.sortedByDescending { it.lastModified() }.take(40)
    }

    fun showGlassMenu(
        context: Context,
        title: String,
        subtitle: String? = null,
        items: List<Pair<String, () -> Unit>>
    ) {
        val d = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(20), dp(24), dp(20))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(0xF00B1020.toInt())
                setStroke(dp(1), 0x44FFFFFF)
            }
        }

        val header = TextView(context).apply {
            text = title
            textSize = 18f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        container.addView(header)

        if (!subtitle.isNullOrBlank()) {
            val sub = TextView(context).apply {
                text = subtitle
                textSize = 12f
                setTextColor(0xAA93C5FD.toInt())
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4); bottomMargin = dp(12) }
            }
            container.addView(sub)
        } else {
            (header.layoutParams as? LinearLayout.LayoutParams)?.bottomMargin = dp(12)
        }

        val listCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        var firstButton: TextView? = null
        for ((label, action) in items) {
            val btn = TextView(context).apply {
                text = label
                textSize = 14.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(11), dp(16), dp(11))
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                layoutParams = LinearLayout.LayoutParams(
                    dp(370),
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
            listCol.addView(btn)
        }

        if (items.size > 7) {
            val scroll = ScrollView(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    dp(360)
                )
                addView(listCol)
            }
            container.addView(scroll)
        } else {
            container.addView(listCol)
        }

        dialog.setContentView(container)
        dialog.show()
        firstButton?.requestFocus()
    }
}
