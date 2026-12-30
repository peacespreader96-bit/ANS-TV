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
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.util.Locale

/**
 * TV system helpers: Wi-Fi settings launcher, live RAM + Storage + Online/Offline stats,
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

    fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))
    }

    fun readSystemStats(context: Context): String {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val ramPart = if (am != null) {
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            val freeMb = mi.availMem / (1024L * 1024L)
            if (freeMb >= 1024L) {
                String.format(Locale.US, "RAM %.1f GB", freeMb / 1024.0)
            } else {
                "RAM $freeMb MB"
            }
        } else {
            "RAM --"
        }

        val storagePart = runCatching {
            val stat = StatFs(Environment.getDataDirectory().path)
            val availBytes = stat.availableBytes
            val availMb = availBytes / (1024L * 1024L)
            if (availMb >= 1024L) {
                String.format(Locale.US, "STR %.1f GB", availMb / 1024.0)
            } else {
                "STR $availMb MB"
            }
        }.getOrDefault("STR --")

        val netPart = if (isOnline(context)) "ONLINE" else "OFFLINE"

        return "$ramPart  ·  $storagePart  ·  $netPart"
    }

    fun openWifiSettings(context: Context) {
        val candidates = listOf(
            Intent(Settings.ACTION_WIFI_SETTINGS),
            Intent(Settings.ACTION_WIRELESS_SETTINGS),
            Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY),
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
                    dp(390),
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

        if (items.size > 8) {
            val scroll = ScrollView(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    dp(380)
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
