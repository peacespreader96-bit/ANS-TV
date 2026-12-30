package com.afrozkhan.anstv

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * ANS Android TV Launcher (KHANS Edition).
 * - Top bar: ONLY ANS wordmark + Day · Date · Time + Wi-Fi + Settings
 * - Center: Live moving KHANS aurora morphing to focused app color
 * - Miracle "WELCOME BOSS" Splash: Plays on TV boot AND power-on wake once window is visible
 *   (0 ms instant on normal Home button returns while TV is already awake)
 * - Dock: Glossy banners, centered even with 1 app, long-press OK to hide/reorder
 */
class MainActivity : Activity() {

    private lateinit var store: AppStore
    private lateinit var auroraView: AuroraView
    private lateinit var contentLayer: FrameLayout
    private lateinit var clockView: TextView
    private lateinit var wifiButton: ImageView
    private lateinit var settingsButton: ImageView
    private lateinit var dockScroll: HorizontalScrollView
    private lateinit var dockRow: LinearLayout
    private lateinit var splashOverlay: LinearLayout
    private lateinit var welcomeTitle: TextView
    private lateinit var welcomeSub: TextView

    private val clockFormat = SimpleDateFormat("EEE · dd MMM · hh:mm a", Locale.US)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var splashAnimator: ValueAnimator? = null
    private var isSplashShowing = false
    private var pendingSplash = false
    private var splashStartUptimeMs = 0L
    private var lastFocusedPkg: String? = null

    private val startSplashRunnable = Runnable {
        if (!isFinishing && !isDestroyed && pendingSplash) {
            pendingSplash = false
            playMiracleSplash()
        }
    }

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_TIME_TICK,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED -> updateClock()
                ConnectivityManager.CONNECTIVITY_ACTION -> updateWifiIndicator()
                Intent.ACTION_SCREEN_ON -> {
                    // TV just woke from standby -> queue the "WELCOME BOSS" splash
                    pendingSplash = true
                    if (hasWindowFocus()) {
                        schedulePendingSplash(350L)
                    }
                }
            }
        }
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshApps()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = AppStore(applicationContext)
        buildUi()
        updateClock()
        updateWifiIndicator()
        registerReceivers()
        refreshApps()

        if (!hasPlayedBootSplash) {
            hasPlayedBootSplash = true
            pendingSplash = true
            // Keep Home hidden behind obsidian until TV boot animation finishes and window gains focus
            prepareSplashHoldState()
        } else {
            splashOverlay.visibility = View.GONE
            contentLayer.alpha = 1f
            auroraView.setSplashState(0f, 1f)
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        // Do NOT cancel an active boot/wake splash when Android TV dispatches a follow-up HOME intent
        if (!isSplashShowing && !pendingSplash) {
            focusBestTile()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && pendingSplash && !isSplashShowing) {
            // Wait 400ms after TV display reveals the window so the boot animation is completely gone
            schedulePendingSplash(400L)
        }
    }

    override fun onResume() {
        super.onResume()
        auroraView.startAnimation()
        updateClock()
        updateWifiIndicator()
        if (pendingSplash && hasWindowFocus() && !isSplashShowing) {
            schedulePendingSplash(400L)
        }
    }

    override fun onPause() {
        super.onPause()
        auroraView.stopAnimation()
    }

    override fun onDestroy() {
        splashAnimator?.cancel()
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(systemReceiver) }
        runCatching { unregisterReceiver(packageReceiver) }
        store.shutdown()
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (isSplashShowing && event.action == KeyEvent.ACTION_DOWN) {
            // Allow skipping with remote after the first 900ms, ignoring stray boot keys
            val elapsed = SystemClock.uptimeMillis() - splashStartUptimeMs
            if (elapsed > 900L && isUserNavKey(event.keyCode)) {
                finishSplashImmediately()
                return true
            }
            return true
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun isUserNavKey(keyCode: Int): Boolean {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
            keyCode == KeyEvent.KEYCODE_ENTER ||
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
            keyCode == KeyEvent.KEYCODE_DPAD_UP ||
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
            keyCode == KeyEvent.KEYCODE_BACK
    }

    private fun schedulePendingSplash(delayMs: Long) {
        prepareSplashHoldState()
        mainHandler.removeCallbacks(startSplashRunnable)
        mainHandler.postDelayed(startSplashRunnable, delayMs)
    }

    private fun prepareSplashHoldState() {
        splashOverlay.visibility = View.VISIBLE
        splashOverlay.alpha = 0f
        splashOverlay.translationY = 0f
        welcomeTitle.scaleX = 0.84f
        welcomeTitle.scaleY = 0.84f
        welcomeSub.alpha = 0f
        contentLayer.alpha = 0f
        dockScroll.translationY = dp(44).toFloat()
        auroraView.setSplashState(0.01f, 0f)
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply {
            setBackgroundColor(0xFF060811.toInt())
            clipChildren = false
            clipToPadding = false
        }

        // Layer 1: Live moving KHANS Aurora
        auroraView = AuroraView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        root.addView(auroraView)

        // Layer 2: Top bar + App Dock
        contentLayer = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            clipChildren = false
            clipToPadding = false
        }

        // --- Minimal Top Bar: ONLY ANS | Day · Date · Time + Wi-Fi + Settings ---
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(44), dp(28), dp(44), dp(12))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        }

        val ansLogo = TextView(this).apply {
            text = "ANS"
            textSize = 24f
            letterSpacing = 0.22f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setShadowLayer(16f, 0f, 0f, 0x8038BDF8.toInt())
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        topBar.addView(ansLogo)

        clockView = TextView(this).apply {
            textSize = 15f
            letterSpacing = 0.08f
            setTextColor(0xE6F1F5F9.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(18) }
        }
        topBar.addView(clockView)

        wifiButton = createTopPillIcon(R.drawable.ic_wifi, "Wi-Fi") {
            QuickActions.toggleOrOpenWifi(this)
            mainHandler.postDelayed({ updateWifiIndicator() }, 1200L)
        }
        topBar.addView(wifiButton)

        settingsButton = createTopPillIcon(R.drawable.ic_settings, "Settings") {
            openSettingsMenu()
        }
        topBar.addView(settingsButton)
        contentLayer.addView(topBar)

        // --- Centered Glossy App Dock ---
        dockRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            clipChildren = false
            clipToPadding = false
            setPadding(dp(44), dp(22), dp(44), dp(26))
        }

        dockScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            clipChildren = false
            clipToPadding = false
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            ).apply { bottomMargin = dp(24) }
            addView(
                dockRow,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER_HORIZONTAL
                )
            )
        }
        contentLayer.addView(dockScroll)
        root.addView(contentLayer)

        // Layer 3: Miracle "Welcome Boss" Boot & Wake Splash Overlay
        splashOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            visibility = View.GONE
        }

        welcomeTitle = TextView(this).apply {
            text = "WELCOME BOSS"
            textSize = 50f
            letterSpacing = 0.28f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setShadowLayer(36f, 0f, 0f, 0xE638BDF8.toInt())
            gravity = Gravity.CENTER
        }
        welcomeSub = TextView(this).apply {
            text = "ANS  ·  KHANS"
            textSize = 16f
            letterSpacing = 0.36f
            setTextColor(0xE093C5FD.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        splashOverlay.addView(welcomeTitle)
        splashOverlay.addView(welcomeSub)
        root.addView(splashOverlay)

        setContentView(root)
    }

    private fun createTopPillIcon(
        drawableRes: Int,
        desc: String,
        onClick: () -> Unit
    ): ImageView {
        val size = dp(42)
        return ImageView(this).apply {
            setImageResource(drawableRes)
            contentDescription = desc
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(10), dp(10), dp(10), dp(10))
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                marginStart = dp(10)
            }
            fun applyPill(focused: Boolean) {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (focused) 0xFF38BDF8.toInt() else 0x24FFFFFF)
                    setStroke(dp(if (focused) 2 else 1), if (focused) Color.WHITE else 0x44FFFFFF)
                }
                setColorFilter(if (focused) 0xFF06131A.toInt() else Color.WHITE)
                animate()
                    .scaleX(if (focused) 1.14f else 1.0f)
                    .scaleY(if (focused) 1.14f else 1.0f)
                    .setDuration(140L)
                    .start()
            }
            applyPill(false)
            setOnFocusChangeListener { _, hasFocus -> applyPill(hasFocus) }
            setOnClickListener { onClick() }
        }
    }

    private fun playMiracleSplash() {
        isSplashShowing = true
        splashStartUptimeMs = SystemClock.uptimeMillis()
        prepareSplashHoldState()

        splashAnimator?.cancel()
        splashAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 3000L
            interpolator = DecelerateInterpolator(1.25f)
            addUpdateListener { anim ->
                val p = anim.animatedValue as Float
                when {
                    p < 0.36f -> {
                        val t = p / 0.36f
                        auroraView.setSplashState(t, 0f)
                        splashOverlay.alpha = t.coerceIn(0f, 1f)
                        val s = 0.84f + 0.18f * t
                        welcomeTitle.scaleX = s
                        welcomeTitle.scaleY = s
                        welcomeSub.alpha = ((t - 0.30f) / 0.70f).coerceIn(0f, 1f)
                    }
                    p < 0.74f -> {
                        // Hold "WELCOME BOSS" clearly visible in full glory
                        auroraView.setSplashState(1f, 0f)
                        splashOverlay.alpha = 1f
                        welcomeTitle.scaleX = 1.02f
                        welcomeTitle.scaleY = 1.02f
                        welcomeSub.alpha = 1f
                    }
                    else -> {
                        val t = ((p - 0.74f) / 0.26f).coerceIn(0f, 1f)
                        splashOverlay.alpha = 1f - t
                        splashOverlay.translationY = -dp(26) * t
                        auroraView.setSplashState(0f, t)
                        contentLayer.alpha = t
                        dockScroll.translationY = dp(44) * (1f - t)
                    }
                }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    finishSplashImmediately()
                }
            })
            start()
        }
    }

    private fun finishSplashImmediately() {
        mainHandler.removeCallbacks(startSplashRunnable)
        splashAnimator?.cancel()
        pendingSplash = false
        isSplashShowing = false
        splashOverlay.visibility = View.GONE
        splashOverlay.translationY = 0f
        contentLayer.alpha = 1f
        dockScroll.translationY = 0f
        auroraView.setSplashState(0f, 1f)
        focusBestTile()
    }

    private fun refreshApps() {
        store.loadAppsAsync { visible, _ ->
            renderDock(visible)
        }
    }

    private fun renderDock(visibleApps: List<TvAppEntry>) {
        dockRow.removeAllViews()

        if (visibleApps.isEmpty()) {
            val emptyBtn = TextView(this).apply {
                text = "+ Add Apps to Home"
                textSize = 15f
                setTextColor(Color.WHITE)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setPadding(dp(28), dp(16), dp(28), dp(16))
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(0x2A38BDF8)
                    setStroke(dp(2), 0xFF38BDF8.toInt())
                }
                setOnClickListener {
                    ManageAppsDialog.show(this@MainActivity, store) {
                        renderDock(store.getVisibleApps())
                    }
                }
            }
            dockRow.addView(emptyBtn)
            if (!isSplashShowing && !pendingSplash) {
                emptyBtn.requestFocus()
            }
            return
        }

        for (entry in visibleApps) {
            val tile = AppTileView(
                context = this,
                app = entry,
                onFocused = { focusedApp ->
                    lastFocusedPkg = focusedApp.packageName
                    auroraView.setFocusAccentColor(focusedApp.accentColor)
                },
                onLaunch = { appToLaunch ->
                    if (!store.launchApp(appToLaunch.packageName)) {
                        Toast.makeText(this, "Cannot launch ${appToLaunch.label}", Toast.LENGTH_SHORT).show()
                    }
                },
                onLongPressMenu = { selectedApp ->
                    openTileMenu(selectedApp)
                }
            )
            dockRow.addView(tile)
        }

        if (!isSplashShowing && !pendingSplash) {
            focusBestTile()
        }
    }

    private fun focusBestTile() {
        if (dockRow.childCount == 0) return
        val targetIndex = (0 until dockRow.childCount).firstOrNull { idx ->
            (dockRow.getChildAt(idx) as? AppTileView)?.app?.packageName == lastFocusedPkg
        } ?: 0
        val child = dockRow.getChildAt(targetIndex)
        child.post { child.requestFocus() }
    }

    private fun openTileMenu(app: TvAppEntry) {
        QuickActions.showGlassMenu(
            context = this,
            title = app.label,
            items = listOf(
                "Remove from Home" to {
                    store.hideApp(app.packageName)
                    renderDock(store.getVisibleApps())
                },
                "Move Left" to {
                    store.moveVisibleApp(app.packageName, -1)
                    lastFocusedPkg = app.packageName
                    renderDock(store.getVisibleApps())
                },
                "Move Right" to {
                    store.moveVisibleApp(app.packageName, +1)
                    lastFocusedPkg = app.packageName
                    renderDock(store.getVisibleApps())
                },
                "Manage All Apps" to {
                    ManageAppsDialog.show(this, store) {
                        renderDock(store.getVisibleApps())
                    }
                },
                "App Info" to {
                    QuickActions.openAppInfo(this, app.packageName)
                }
            )
        )
    }

    private fun openSettingsMenu() {
        QuickActions.showGlassMenu(
            context = this,
            title = "ANS Settings",
            items = listOf(
                "Manage Home Apps (Show / Hide)" to {
                    ManageAppsDialog.show(this, store) {
                        renderDock(store.getVisibleApps())
                    }
                },
                "Replay \"Welcome Boss\" Splash" to {
                    playMiracleSplash()
                },
                "Refresh Installed Apps" to {
                    refreshApps()
                },
                "Android TV System Settings" to {
                    QuickActions.openTvSettings(this)
                }
            )
        )
    }

    private fun updateClock() {
        clockView.text = clockFormat.format(Date()).uppercase(Locale.US)
    }

    private fun updateWifiIndicator() {
        val connected = QuickActions.isWifiConnected(this)
        wifiButton.alpha = if (connected) 1.0f else 0.45f
    }

    private fun registerReceivers() {
        val sysFilter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(ConnectivityManager.CONNECTIVITY_ACTION)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        registerReceiver(systemReceiver, sysFilter)

        val pkgFilter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        registerReceiver(packageReceiver, pkgFilter)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private var hasPlayedBootSplash = false
    }
}
