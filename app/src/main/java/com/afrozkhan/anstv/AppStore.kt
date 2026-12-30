package com.afrozkhan.anstv

import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import kotlin.math.abs

data class TvAppEntry(
    val packageName: String,
    val label: String,
    val defaultLabel: String,
    val banner: Drawable?,
    val icon: Drawable?,
    val accentColor: Int,
    val isHidden: Boolean,
    val hasCustomBanner: Boolean
)

/**
 * Pure testable ordering & visibility logic — supports 1 app or 50 apps.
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

class AppStore(
    private val context: Context,
    val prefs: PrefsStore
) {
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var allAppsCache: List<TvAppEntry> = emptyList()

    fun getCachedAllApps(): List<TvAppEntry> = allAppsCache

    fun getVisibleApps(): List<TvAppEntry> {
        val all = allAppsCache
        val hidden = prefs.getHiddenPackages()
        val savedOrder = prefs.getSavedOrder()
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
            mainHandler.post { onLoaded(visible, loaded) }
        }
    }

    fun hideApp(packageName: String) {
        val hidden = prefs.getHiddenPackages().toMutableSet()
        hidden.add(packageName)
        prefs.saveHiddenPackages(hidden)
    }

    fun showApp(packageName: String) {
        val hidden = prefs.getHiddenPackages().toMutableSet()
        hidden.remove(packageName)
        prefs.saveHiddenPackages(hidden)
    }

    fun setHiddenState(packageName: String, hidden: Boolean) {
        if (hidden) hideApp(packageName) else showApp(packageName)
    }

    fun showAllApps() {
        prefs.saveHiddenPackages(emptySet())
    }

    fun moveVisibleApp(packageName: String, delta: Int) {
        val currentVisible = getVisibleApps().map { it.packageName }
        val updatedVisible = AppOrderLogic.movePackage(currentVisible, packageName, delta)
        val hidden = prefs.getHiddenPackages()
        val combined = LinkedHashSet<String>().apply {
            addAll(updatedVisible)
            addAll(prefs.getSavedOrder().filter { it in hidden })
        }
        prefs.saveOrder(combined.toList())
    }

    fun renameApp(packageName: String, customName: String?) {
        prefs.setCustomAppName(packageName, customName)
    }

    /**
     * Imports a local image file or content URI, downscales cleanly to 640x360 banner size,
     * and saves it into app-private storage so it survives reboots with zero permission loss.
     */
    fun saveCustomBannerFromSource(packageName: String, source: String): Boolean {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStream(source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
            var sample = 1
            while (bounds.outWidth / sample > 640 || bounds.outHeight / sample > 360) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = openStream(source)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: return false
            try {
                val target = prefs.customBannerFile(packageName)
                FileOutputStream(target).use { fos ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, 90, fos)
                }
                true
            } finally {
                bmp.recycle()
            }
        }.getOrDefault(false)
    }

    fun clearCustomBanner(packageName: String) {
        prefs.clearCustomBanner(packageName)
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

    private fun queryInstalledApps(): List<TvAppEntry> {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val hidden = prefs.getHiddenPackages()

        val resolved = LinkedHashMap<String, ResolveInfo>()

        val leanbackIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        for (ri in pm.queryIntentActivities(leanbackIntent, 0)) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg != selfPkg && !resolved.containsKey(pkg)) resolved[pkg] = ri
        }

        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        for (ri in pm.queryIntentActivities(launcherIntent, 0)) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg != selfPkg && !resolved.containsKey(pkg)) resolved[pkg] = ri
        }

        val entries = ArrayList<TvAppEntry>(resolved.size)
        for ((pkg, ri) in resolved) {
            val defaultLabel = runCatching { ri.loadLabel(pm).toString().trim() }
                .getOrDefault(pkg)
                .ifBlank { pkg }
            val label = prefs.getCustomAppName(pkg) ?: defaultLabel

            val customBanner = loadCustomBannerDrawable(pkg)
            val banner = customBanner ?: runCatching {
                ri.activityInfo.loadBanner(pm) ?: pm.getApplicationBanner(pkg)
            }.getOrNull()
            val icon = if (banner == null) runCatching { ri.loadIcon(pm) }.getOrNull() else null
            val accent = extractDominantColor(banner ?: icon, pkg)

            entries.add(
                TvAppEntry(
                    packageName = pkg,
                    label = label,
                    defaultLabel = defaultLabel,
                    banner = banner,
                    icon = icon,
                    accentColor = accent,
                    isHidden = pkg in hidden,
                    hasCustomBanner = customBanner != null
                )
            )
        }
        return entries.sortedBy { it.label.lowercase() }
    }

    private fun loadCustomBannerDrawable(pkg: String): Drawable? {
        if (!prefs.hasCustomBanner(pkg)) return null
        return runCatching {
            val bmp = BitmapFactory.decodeFile(prefs.customBannerFile(pkg).absolutePath) ?: return null
            BitmapDrawable(context.resources, bmp)
        }.getOrNull()
    }

    private fun openStream(source: String) =
        if (source.startsWith("content://") || source.startsWith("file://")) {
            context.contentResolver.openInputStream(Uri.parse(source))
        } else {
            val f = File(source)
            if (f.exists()) f.inputStream() else null
        }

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
                        if (hsv[2] < 0.15f) continue
                        val score = hsv[1] * 2.2f + (1f - abs(hsv[2] - 0.65f))
                        if (score > bestScore) {
                            bestScore = score
                            bestColor = pixel
                        }
                    }
                }
                if (bestColor != 0) return bestColor
            } catch (_: Throwable) {
                // Fallback hue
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
}
