package com.afrozkhan.anstv

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

data class TvAppEntry(
    val packageName: String,
    val label: String,
    val banner: Drawable?,
    val icon: Drawable?,
    val accentColor: Int,
    val isHidden: Boolean
)

/**
 * Pure, testable ordering/visibility logic + fast background PackageManager loader.
 * Supports keeping any subset of apps on Home — down to a single app.
 */
object AppOrderLogic {
    fun computeOrderedApps(
        allPackageNames: List<String>,
        labelsByPkg: Map<String, String>,
        savedOrder: List<String>,
        hiddenSet: Set<String>
    ): List<String> {
        val installed = allPackageNames.toSet()
        val ordered = LinkedHashSet<String>()
        for (pkg in savedOrder) {
            if (pkg in installed) ordered.add(pkg)
        }
        val remaining = allPackageNames
            .filter { it !in ordered }
            .sortedBy { (labelsByPkg[it] ?: it).lowercase() }
        ordered.addAll(remaining)
        return ordered.filter { it !in hiddenSet }
    }

    fun movePackage(currentOrder: List<String>, pkg: String, delta: Int): List<String> {
        val idx = currentOrder.indexOf(pkg)
        if (idx < 0) return currentOrder
        val nextIdx = (idx + delta).coerceIn(0, currentOrder.lastIndex)
        if (idx == nextIdx) return currentOrder
        val mutable = currentOrder.toMutableList()
        val item = mutable.removeAt(idx)
        mutable.add(nextIdx, item)
        return mutable
    }
}

class AppStore(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var allAppsCache: List<TvAppEntry> = emptyList()

    fun getCachedAllApps(): List<TvAppEntry> = allAppsCache

    fun getVisibleApps(): List<TvAppEntry> {
        val all = allAppsCache
        val hidden = getHiddenPackages()
        val savedOrder = getSavedOrder()
        val byPkg = all.associateBy { it.packageName }
        val labels = all.associate { it.packageName to it.label }
        val orderedVisible = AppOrderLogic.computeOrderedApps(
            allPackageNames = all.map { it.packageName },
            labelsByPkg = labels,
            savedOrder = savedOrder,
            hiddenSet = hidden
        )
        return orderedVisible.mapNotNull { byPkg[it]?.copy(isHidden = false) }
    }

    fun loadAppsAsync(onLoaded: (visible: List<TvAppEntry>, all: List<TvAppEntry>) -> Unit) {
        executor.execute {
            val loaded = queryInstalledApps()
            allAppsCache = loaded
            val visible = getVisibleApps()
            mainHandler.post {
                onLoaded(visible, loaded)
            }
        }
    }

    fun hideApp(packageName: String) {
        val hidden = getHiddenPackages().toMutableSet()
        hidden.add(packageName)
        saveHiddenPackages(hidden)
    }

    fun showApp(packageName: String) {
        val hidden = getHiddenPackages().toMutableSet()
        hidden.remove(packageName)
        saveHiddenPackages(hidden)
    }

    fun setHiddenState(packageName: String, hidden: Boolean) {
        if (hidden) hideApp(packageName) else showApp(packageName)
    }

    fun showAllApps() {
        saveHiddenPackages(emptySet())
    }

    fun keepOnly(packageNames: Set<String>) {
        val hidden = allAppsCache
            .map { it.packageName }
            .filterTo(LinkedHashSet()) { it !in packageNames }
        saveHiddenPackages(hidden)
    }

    fun moveVisibleApp(packageName: String, delta: Int) {
        val currentVisible = getVisibleApps().map { it.packageName }
        val updatedVisible = AppOrderLogic.movePackage(currentVisible, packageName, delta)
        val hidden = getHiddenPackages()
        val combined = LinkedHashSet<String>().apply {
            addAll(updatedVisible)
            addAll(getSavedOrder().filter { it in hidden })
        }
        saveOrder(combined.toList())
    }

    fun launchApp(packageName: String): Boolean {
        val pm = context.packageManager
        val intent = pm.getLeanbackLaunchIntentForPackage(packageName)
            ?: pm.getLaunchIntentForPackage(packageName)
            ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun getHiddenPackages(): Set<String> {
        return prefs.getStringSet(KEY_HIDDEN, emptySet())?.toSet() ?: emptySet()
    }

    private fun saveHiddenPackages(set: Set<String>) {
        prefs.edit().putStringSet(KEY_HIDDEN, set).apply()
    }

    private fun getSavedOrder(): List<String> {
        val raw = prefs.getString(KEY_ORDER, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(',').filter { it.isNotBlank() }
    }

    private fun saveOrder(order: List<String>) {
        prefs.edit().putString(KEY_ORDER, order.joinToString(",")).apply()
    }

    private fun queryInstalledApps(): List<TvAppEntry> {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val hidden = getHiddenPackages()

        val resolved = LinkedHashMap<String, ResolveInfo>()

        // 1. Official Android TV (Leanback) apps first
        val leanbackIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        for (ri in pm.queryIntentActivities(leanbackIntent, 0)) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg != selfPkg && !resolved.containsKey(pkg)) {
                resolved[pkg] = ri
            }
        }

        // 2. Sideloaded phone apps (Send Files to TV, SmartTube, custom APKs)
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        for (ri in pm.queryIntentActivities(launcherIntent, 0)) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg != selfPkg && !resolved.containsKey(pkg)) {
                resolved[pkg] = ri
            }
        }

        val entries = ArrayList<TvAppEntry>(resolved.size)
        for ((pkg, ri) in resolved) {
            val label = runCatching { ri.loadLabel(pm).toString().trim() }
                .getOrDefault(pkg)
                .ifBlank { pkg }
            val banner = runCatching {
                ri.activityInfo.loadBanner(pm) ?: pm.getApplicationBanner(pkg)
            }.getOrNull()
            val icon = runCatching {
                ri.loadIcon(pm)
            }.getOrNull()
            val accent = extractDominantColor(banner ?: icon, pkg)
            entries.add(
                TvAppEntry(
                    packageName = pkg,
                    label = label,
                    banner = banner,
                    icon = icon,
                    accentColor = accent,
                    isHidden = pkg in hidden
                )
            )
        }
        return entries.sortedBy { it.label.lowercase() }
    }

    /**
     * Ultra-fast 8x8 pixel sample dominant color extractor (<0.2 ms, zero Palette dependency).
     */
    private fun extractDominantColor(drawable: Drawable?, fallbackSeed: String): Int {
        if (drawable != null) {
            val bmp = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(bmp)
                drawable.setBounds(0, 0, 8, 8)
                drawable.draw(canvas)

                var bestColor = 0
                var bestScore = -1f
                val hsv = FloatArray(3)
                for (y in 0 until 8) {
                    for (x in 0 until 8) {
                        val pixel = bmp.getPixel(x, y)
                        if (Color.alpha(pixel) < 120) continue
                        Color.colorToHSV(pixel, hsv)
                        // Prefer saturated, non-black, non-pure-white pixels
                        val sat = hsv[1]
                        val v = hsv[2]
                        if (v < 0.15f) continue
                        val score = sat * 2.2f + (1f - kotlin.math.abs(v - 0.65f))
                        if (score > bestScore) {
                            bestScore = score
                            bestColor = pixel
                        }
                    }
                }
                if (bestColor != 0) return bestColor
            } catch (_: Throwable) {
                // Fall through to deterministic vivid hue
            } finally {
                bmp.recycle()
            }
        }
        val hue = ((fallbackSeed.hashCode() and 0x7FFFFFFF) % 360).toFloat()
        return Color.HSVToColor(floatArrayOf(hue, 0.72f, 0.88f))
    }

    fun shutdown() {
        executor.shutdownNow()
    }

    companion object {
        private const val PREFS_NAME = "ans_launcher_prefs"
        private const val KEY_HIDDEN = "hidden_packages"
        private const val KEY_ORDER = "package_order"
    }
}
