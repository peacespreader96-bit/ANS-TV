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
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/**
 * ANS v2.0 Android TV Launcher:
 * - Real OpenGL ES 2.0 GLSL fragment shader aurora + 4 themes + custom JPG/MP4 wallpaper
 * - One-time customizable branding (ANS / KHANS / WELCOME BOSS)
 * - Synthesized PS5/tvOS startup swell & tactile D-pad clicks
 * - Boot & Power-On Miracle Splash (0 ms instant on normal Home return)
 * - Minimal Top Bar + optional Live System Stats Pill
 * - Centered Home Dock + Press-Down Full App Drawer
 * - Idle Screensaver Mode with floating clock
 */
class MainActivity : Activity() {

    private lateinit var prefs: PrefsStore
    private lateinit var store: AppStore
    private lateinit var sound: SoundEngine
    private lateinit var updater: AppUpdater
    private var availableRelease: ReleaseInfo? = null

    private lateinit var backdrop: AuroraBackdropContainer
    private lateinit var contentLayer: FrameLayout
    private lateinit var brandLogoView: TextView
    private lateinit var statsPillView: TextView
    private lateinit var clockView: TextView
    private lateinit var wifiButton: ImageView
    private lateinit var settingsButton: ImageView
    private lateinit var dockScroll: HorizontalScrollView
    private lateinit var dockRow: LinearLayout
    private lateinit var drawerHintView: TextView

    // Press-Down Full App Drawer
    private lateinit var drawerOverlay: LinearLayout
    private lateinit var drawerGrid: GridLayout
    private var isDrawerOpen = false

    // Boot / Wake Miracle Splash
    private lateinit var splashOverlay: LinearLayout
    private lateinit var welcomeTitle: TextView
    private lateinit var welcomeSub: TextView
    private var splashAnimator: ValueAnimator? = null
    private var isSplashShowing = false
    private var pendingSplash = false
    private var splashStartUptimeMs = 0L

    // Idle Screensaver Overlay
    private lateinit var screensaverOverlay: FrameLayout
    private lateinit var screensaverClockBox: LinearLayout
    private lateinit var screensaverTime: TextView
    private lateinit var screensaverDate: TextView
    private var isScreensaverActive = false

    private val clockFormat = SimpleDateFormat("EEE · dd MMM · hh:mm a", Locale.US)
    private val ssTimeFormat = SimpleDateFormat("hh:mm", Locale.US)
    private val ssDateFormat = SimpleDateFormat("EEEE · dd MMM", Locale.US)

    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastFocusedPkg: String? = null
    private var pendingBannerTargetPkg: String? = null

    private val startSplashRunnable = Runnable {
        if (!isFinishing && !isDestroyed && pendingSplash) {
            pendingSplash = false
            playMiracleSplash()
        }
    }

    private val idleTimeoutRunnable = Runnable {
        if (!isFinishing && !isDestroyed && !isSplashShowing && !isDrawerOpen) {
            enterScreensaver()
        }
    }

    private val screensaverDriftRunnable = object : Runnable {
        override fun run() {
            if (!isScreensaverActive) return
            updateClock()
            val maxX = (screensaverOverlay.width - screensaverClockBox.width - dp(96)).coerceAtLeast(dp(40))
            val maxY = (screensaverOverlay.height - screensaverClockBox.height - dp(96)).coerceAtLeast(dp(40))
            val tx = dp(48) + Random.nextInt(maxX)
            val ty = dp(48) + Random.nextInt(maxY)
            screensaverClockBox.animate()
                .x(tx.toFloat())
                .y(ty.toFloat())
                .setDuration(2400L)
                .setInterpolator(DecelerateInterpolator())
                .start()
            mainHandler.postDelayed(this, 18_000L)
        }
    }

    private val statsRefreshRunnable = object : Runnable {
        override fun run() {
            if (prefs.showStatsPill && !isFinishing) {
                statsPillView.text = QuickActions.readSystemStats(this@MainActivity)
                mainHandler.postDelayed(this, 4000L)
            }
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
                    exitScreensaver()
                    pendingSplash = true
                    if (hasWindowFocus()) schedulePendingSplash(350L)
                }
            }
        }
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshApps()
        runSilentUpdateCheck()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = PrefsStore(applicationContext)
        store = AppStore(applicationContext, prefs)
        sound = SoundEngine(applicationContext, prefs)
        updater = AppUpdater(applicationContext)

        buildUi()
        applySavedCustomization()
        updateClock()
        updateWifiIndicator()
        registerReceivers()
        refreshApps()

        if (!prefs.isBrandSetupDone) {
            // First-run one-time brand personalization dialog
            splashOverlay.visibility = View.GONE
            contentLayer.alpha = 1f
            backdrop.setSplashState(0f, 1f)
            mainHandler.postDelayed({
                ManageDialogs.showBrandSetupDialog(this, prefs, isFirstRun = true) {
                    applySavedCustomization()
                    hasPlayedBootSplash = true
                    playMiracleSplash()
                }
            }, 250L)
        } else if (!hasPlayedBootSplash) {
            hasPlayedBootSplash = true
            pendingSplash = true
            prepareSplashHoldState()
        } else {
            splashOverlay.visibility = View.GONE
            contentLayer.alpha = 1f
            backdrop.setSplashState(0f, 1f)
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        exitScreensaver()
        if (isDrawerOpen) closeDrawer()
        if (!isSplashShowing && !pendingSplash) {
            focusBestTile()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && pendingSplash && !isSplashShowing) {
            schedulePendingSplash(400L)
        }
        if (hasFocus) resetIdleTimer()
    }

    override fun onResume() {
        super.onResume()
        backdrop.onHostResume()
        updateClock()
        updateWifiIndicator()
        syncStatsPillLoop()
        resetIdleTimer()
        if (pendingSplash && hasWindowFocus() && !isSplashShowing) {
            schedulePendingSplash(400L)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN && !isDrawerOpen) {
            drawerGrid.removeAllViews()
        }
    }

    override fun onPause() {
        super.onPause()
        backdrop.onHostPause()
        mainHandler.removeCallbacks(idleTimeoutRunnable)
        mainHandler.removeCallbacks(statsRefreshRunnable)
    }

    override fun onDestroy() {
        splashAnimator?.cancel()
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(systemReceiver) }
        runCatching { unregisterReceiver(packageReceiver) }
        backdrop.onHostDestroy()
        sound.release()
        updater.shutdown()
        store.shutdown()
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (isScreensaverActive) {
                exitScreensaver()
                return true
            }
            resetIdleTimer()

            if (isSplashShowing) {
                val elapsed = SystemClock.uptimeMillis() - splashStartUptimeMs
                if (elapsed > 900L && isUserNavKey(event.keyCode)) {
                    finishSplashImmediately()
                }
                return true
            }

            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (isDrawerOpen) {
                    closeDrawer()
                    return true
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        when (requestCode) {
            REQ_PICK_WALLPAPER_IMAGE -> {
                prefs.wallpaperMode = WallpaperMode.IMAGE
                prefs.wallpaperSource = uri.toString()
                backdrop.applyWallpaper(WallpaperMode.IMAGE, uri.toString())
            }
            REQ_PICK_WALLPAPER_VIDEO -> {
                prefs.wallpaperMode = WallpaperMode.VIDEO
                prefs.wallpaperSource = uri.toString()
                backdrop.applyWallpaper(WallpaperMode.VIDEO, uri.toString())
            }
            REQ_PICK_APP_BANNER -> {
                val pkg = pendingBannerTargetPkg ?: return
                pendingBannerTargetPkg = null
                if (store.saveCustomBannerFromSource(pkg, uri.toString())) {
                    refreshApps()
                    Toast.makeText(this, "Custom banner applied", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Could not load image", Toast.LENGTH_SHORT).show()
                }
            }
        }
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

    private fun buildUi() {
        val root = FrameLayout(this).apply {
            setBackgroundColor(0xFF050710.toInt())
            clipChildren = false
            clipToPadding = false
        }

        // Layer 1: GLSL OpenGL ES 2.0 Aurora / Custom Photo or Video Loop + Holographic Wordmark
        backdrop = AuroraBackdropContainer(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        root.addView(backdrop)

        // Layer 2: Minimal Top Bar + Centered Hero App Dock
        contentLayer = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            clipChildren = false
            clipToPadding = false
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(44), dp(26), dp(44), dp(10))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        }

        brandLogoView = TextView(this).apply {
            textSize = 24f
            letterSpacing = 0.22f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setShadowLayer(16f, 0f, 0f, 0x8038BDF8.toInt())
        }
        topBar.addView(brandLogoView)

        statsPillView = TextView(this).apply {
            textSize = 11.5f
            letterSpacing = 0.06f
            setTextColor(0xCC93C5FD.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(12), dp(5), dp(12), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dp(99).toFloat()
                setColor(0x22FFFFFF)
                setStroke(dp(1), 0x33FFFFFF)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(16) }
            visibility = View.GONE
        }
        topBar.addView(statsPillView)

        // Flexible spacer
        topBar.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        })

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
            sound.playConfirm()
            QuickActions.toggleOrOpenWifi(this)
            mainHandler.postDelayed({ updateWifiIndicator() }, 1200L)
        }
        topBar.addView(wifiButton)

        settingsButton = createTopPillIcon(R.drawable.ic_settings, "Settings") {
            sound.playConfirm()
            openSettingsMenu()
        }
        topBar.addView(settingsButton)
        contentLayer.addView(topBar)

        // Centered Glossy App Dock + subtle "Press Down for All Apps" hint
        val dockColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            ).apply { bottomMargin = dp(14) }
        }

        dockRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            clipChildren = false
            clipToPadding = false
            setPadding(dp(44), dp(22), dp(44), dp(14))
        }

        dockScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            addView(
                dockRow,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER_HORIZONTAL
                )
            )
        }
        dockColumn.addView(dockScroll)

        drawerHintView = TextView(this).apply {
            text = "▾  ALL APPS"
            textSize = 11f
            letterSpacing = 0.22f
            setTextColor(0x66E2E8F0)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        dockColumn.addView(drawerHintView)
        contentLayer.addView(dockColumn)
        root.addView(contentLayer)

        // Layer 3: Press-Down Full App Drawer Overlay
        drawerOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(44), dp(30), dp(44), dp(24))
            setBackgroundColor(0xEB070B18.toInt())
            visibility = View.GONE
            alpha = 0f
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val drawerHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(16) }
        }
        drawerHeader.addView(TextView(this).apply {
            text = "ALL APPS"
            textSize = 20f
            letterSpacing = 0.18f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        drawerHeader.addView(TextView(this).apply {
            text = "Long-press OK to Pin, Rename or Change Banner  ·  BACK to close"
            textSize = 12f
            setTextColor(0x99CBD5E1.toInt())
        })
        drawerOverlay.addView(drawerHeader)

        drawerGrid = GridLayout(this).apply {
            columnCount = 5
            clipChildren = false
            clipToPadding = false
            setPadding(dp(6), dp(8), dp(6), dp(24))
        }
        val drawerScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            addView(drawerGrid)
        }
        drawerOverlay.addView(drawerScroll)
        root.addView(drawerOverlay)

        // Layer 4: Idle Screensaver Floating Clock
        screensaverOverlay = FrameLayout(this).apply {
            visibility = View.GONE
            alpha = 0f
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        screensaverClockBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        screensaverTime = TextView(this).apply {
            textSize = 54f
            letterSpacing = 0.08f
            setTextColor(0xCCFFFFFF.toInt())
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setShadowLayer(20f, 0f, 0f, 0x8038BDF8.toInt())
        }
        screensaverDate = TextView(this).apply {
            textSize = 15f
            letterSpacing = 0.16f
            setTextColor(0x9993C5FD.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        screensaverClockBox.addView(screensaverTime)
        screensaverClockBox.addView(screensaverDate)
        screensaverOverlay.addView(screensaverClockBox)
        root.addView(screensaverOverlay)

        // Layer 5: Miracle Boot & Wake Splash Overlay
        splashOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        welcomeTitle = TextView(this).apply {
            textSize = 50f
            letterSpacing = 0.28f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setShadowLayer(36f, 0f, 0f, 0xE638BDF8.toInt())
            gravity = Gravity.CENTER
        }
        welcomeSub = TextView(this).apply {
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

    private fun applySavedCustomization() {
        brandLogoView.text = prefs.brandTopLeft.uppercase(Locale.US)
        welcomeTitle.text = prefs.splashGreeting.uppercase(Locale.US)
        welcomeSub.text = "${prefs.brandTopLeft.uppercase(Locale.US)}  ·  ${prefs.brandCenterAurora.uppercase(Locale.US)}"
        backdrop.applyBranding(prefs.brandCenterAurora)
        backdrop.applyTheme(prefs.auroraTheme)
        backdrop.setMotionEnabled(prefs.auroraMotionEnabled)
        backdrop.applyWallpaper(prefs.wallpaperMode, prefs.wallpaperSource)
        syncStatsPillLoop()
    }

    private fun syncStatsPillLoop() {
        mainHandler.removeCallbacks(statsRefreshRunnable)
        if (prefs.showStatsPill) {
            statsPillView.visibility = View.VISIBLE
            statsPillView.text = QuickActions.readSystemStats(this)
            mainHandler.postDelayed(statsRefreshRunnable, 4000L)
        } else {
            statsPillView.visibility = View.GONE
        }
    }

    private fun createTopPillIcon(drawableRes: Int, desc: String, onClick: () -> Unit): ImageView {
        val size = dp(42)
        return ImageView(this).apply {
            setImageResource(drawableRes)
            contentDescription = desc
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(10), dp(10), dp(10), dp(10))
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(size, size).apply { marginStart = dp(10) }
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
            setOnFocusChangeListener { _, hasFocus ->
                applyPill(hasFocus)
                if (hasFocus) sound.playTick()
            }
            setOnClickListener { onClick() }
        }
    }

    // --- Miracle Boot / Wake Splash ---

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
        backdrop.setSplashState(0.01f, 0f)
    }

    private fun playMiracleSplash() {
        isSplashShowing = true
        splashStartUptimeMs = SystemClock.uptimeMillis()
        prepareSplashHoldState()
        sound.playBootSwell()

        splashAnimator?.cancel()
        splashAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 3000L
            interpolator = DecelerateInterpolator(1.25f)
            addUpdateListener { anim ->
                val p = anim.animatedValue as Float
                when {
                    p < 0.36f -> {
                        val t = p / 0.36f
                        backdrop.setSplashState(t, 0f)
                        splashOverlay.alpha = t.coerceIn(0f, 1f)
                        val s = 0.84f + 0.18f * t
                        welcomeTitle.scaleX = s
                        welcomeTitle.scaleY = s
                        welcomeSub.alpha = ((t - 0.30f) / 0.70f).coerceIn(0f, 1f)
                    }
                    p < 0.74f -> {
                        backdrop.setSplashState(1f, 0f)
                        splashOverlay.alpha = 1f
                        welcomeTitle.scaleX = 1.02f
                        welcomeTitle.scaleY = 1.02f
                        welcomeSub.alpha = 1f
                    }
                    else -> {
                        val t = ((p - 0.74f) / 0.26f).coerceIn(0f, 1f)
                        splashOverlay.alpha = 1f - t
                        splashOverlay.translationY = -dp(26) * t
                        backdrop.setSplashState(0f, t)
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
        backdrop.setSplashState(0f, 1f)
        focusBestTile()
        resetIdleTimer()
    }

    // --- Idle Screensaver ---

    private fun resetIdleTimer() {
        mainHandler.removeCallbacks(idleTimeoutRunnable)
        val timeoutSec = prefs.screensaverTimeoutSec
        if (timeoutSec > 0 && !isSplashShowing && !isDrawerOpen) {
            mainHandler.postDelayed(idleTimeoutRunnable, timeoutSec * 1000L)
        }
    }

    private fun enterScreensaver() {
        if (isScreensaverActive) return
        isScreensaverActive = true
        backdrop.setIdleMode(true)
        contentLayer.animate().alpha(0f).setDuration(800L).start()
        updateClock()
        screensaverOverlay.visibility = View.VISIBLE
        screensaverOverlay.animate().alpha(1f).setDuration(900L).start()
        mainHandler.removeCallbacks(screensaverDriftRunnable)
        mainHandler.post(screensaverDriftRunnable)
    }

    private fun exitScreensaver() {
        if (!isScreensaverActive) return
        isScreensaverActive = false
        mainHandler.removeCallbacks(screensaverDriftRunnable)
        backdrop.setIdleMode(false)
        screensaverOverlay.animate()
            .alpha(0f)
            .setDuration(260L)
            .withEndAction { screensaverOverlay.visibility = View.GONE }
            .start()
        contentLayer.animate().alpha(1f).setDuration(260L).start()
        focusBestTile()
        resetIdleTimer()
    }

    // --- Dock & Press-Down Full App Drawer ---

    private fun refreshApps() {
        store.loadAppsAsync { visible, all ->
            renderDock(visible)
            if (isDrawerOpen) renderDrawer(all)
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
                    ManageDialogs.showManageAppsDialog(this@MainActivity, store) {
                        renderDock(store.getVisibleApps())
                    }
                }
            }
            dockRow.addView(emptyBtn)
            if (!isSplashShowing && !pendingSplash) emptyBtn.requestFocus()
            return
        }

        for (entry in visibleApps) {
            val tile = AppTileView(
                context = this,
                app = entry,
                compact = false,
                onFocused = { focusedApp ->
                    lastFocusedPkg = focusedApp.packageName
                    backdrop.setFocusAccentColor(focusedApp.accentColor)
                    sound.playTick()
                },
                onLaunch = { appToLaunch ->
                    sound.playConfirm()
                    if (!store.launchApp(appToLaunch.packageName)) {
                        Toast.makeText(this, "Cannot launch ${appToLaunch.label}", Toast.LENGTH_SHORT).show()
                    }
                },
                onLongPressMenu = { selectedApp ->
                    sound.playConfirm()
                    openTileMenu(selectedApp, fromDrawer = false)
                },
                onDpadDownFromTile = {
                    openDrawer()
                    true
                }
            )
            dockRow.addView(tile)
        }

        if (!isSplashShowing && !pendingSplash && !isDrawerOpen) {
            focusBestTile()
        }
    }

    private fun openDrawer() {
        if (isDrawerOpen) return
        isDrawerOpen = true
        mainHandler.removeCallbacks(idleTimeoutRunnable)
        sound.playConfirm()
        renderDrawer(store.getCachedAllApps())
        drawerOverlay.visibility = View.VISIBLE
        drawerOverlay.translationY = dp(48).toFloat()
        drawerOverlay.alpha = 0f
        drawerOverlay.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(220L)
            .setInterpolator(DecelerateInterpolator())
            .start()
        if (drawerGrid.childCount > 0) {
            drawerGrid.getChildAt(0).post { drawerGrid.getChildAt(0).requestFocus() }
        }
    }

    private fun closeDrawer() {
        if (!isDrawerOpen) return
        isDrawerOpen = false
        sound.playTick()
        drawerOverlay.animate()
            .alpha(0f)
            .translationY(dp(40).toFloat())
            .setDuration(180L)
            .withEndAction {
                drawerOverlay.visibility = View.GONE
                drawerGrid.removeAllViews()
                focusBestTile()
                resetIdleTimer()
            }
            .start()
    }

    private fun renderDrawer(allApps: List<TvAppEntry>) {
        drawerGrid.removeAllViews()
        val cols = 5
        for ((index, entry) in allApps.withIndex()) {
            val isTopRow = index < cols
            val tile = AppTileView(
                context = this,
                app = entry,
                compact = true,
                onFocused = { focusedApp ->
                    backdrop.setFocusAccentColor(focusedApp.accentColor)
                    sound.playTick()
                },
                onLaunch = { appToLaunch ->
                    sound.playConfirm()
                    closeDrawer()
                    if (!store.launchApp(appToLaunch.packageName)) {
                        Toast.makeText(this, "Cannot launch ${appToLaunch.label}", Toast.LENGTH_SHORT).show()
                    }
                },
                onLongPressMenu = { selectedApp ->
                    sound.playConfirm()
                    openTileMenu(selectedApp, fromDrawer = true)
                },
                onDpadUpFromTile = if (isTopRow) {
                    { closeDrawer(); true }
                } else null
            )
            drawerGrid.addView(tile)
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

    // --- Glass Menus ---

    private fun openTileMenu(app: TvAppEntry, fromDrawer: Boolean) {
        val isHidden = app.packageName in prefs.getHiddenPackages()
        val items = ArrayList<Pair<String, () -> Unit>>()

        if (isHidden) {
            items.add("Pin to Home Dock" to {
                store.showApp(app.packageName)
                renderDock(store.getVisibleApps())
            })
        } else {
            items.add("Remove from Home Dock" to {
                store.hideApp(app.packageName)
                renderDock(store.getVisibleApps())
            })
        }

        if (!fromDrawer && !isHidden) {
            items.add("Move Left" to {
                store.moveVisibleApp(app.packageName, -1)
                lastFocusedPkg = app.packageName
                renderDock(store.getVisibleApps())
            })
            items.add("Move Right" to {
                store.moveVisibleApp(app.packageName, +1)
                lastFocusedPkg = app.packageName
                renderDock(store.getVisibleApps())
            })
        }

        items.add("Rename App" to {
            ManageDialogs.showRenameAppDialog(this, app, store) { refreshApps() }
        })
        items.add("Set Custom Banner Image" to {
            pickCustomBanner(app.packageName)
        })
        if (app.hasCustomBanner) {
            items.add("Reset Original Banner" to {
                store.clearCustomBanner(app.packageName)
                refreshApps()
            })
        }
        items.add("Manage Home Dock" to {
            ManageDialogs.showManageAppsDialog(this, store) { renderDock(store.getVisibleApps()) }
        })
        items.add("App Info" to {
            QuickActions.openAppInfo(this, app.packageName)
        })

        QuickActions.showGlassMenu(this, app.label, app.packageName, items)
    }

    private fun openSettingsMenu() {
        val statsSummary = QuickActions.readSystemStats(this)
        val motionLabel = if (prefs.auroraMotionEnabled) "DRIFT" else "STATIC"
        val soundLabel = if (prefs.soundEnabled) "ON" else "OFF"
        val pillLabel = if (prefs.showStatsPill) "ON" else "OFF"
        val ssLabel = when (prefs.screensaverTimeoutSec) {
            0 -> "OFF"
            60 -> "1 min"
            120 -> "2 min"
            300 -> "5 min"
            else -> "${prefs.screensaverTimeoutSec}s"
        }

        QuickActions.showGlassMenu(
            context = this,
            title = "${prefs.brandTopLeft} Settings",
            subtitle = statsSummary,
            items = listOf(
                "Manage Home Dock (Show / Hide)" to {
                    ManageDialogs.showManageAppsDialog(this, store) { renderDock(store.getVisibleApps()) }
                },
                "Open Full App Drawer" to { openDrawer() },
                "Aurora Theme (${prefs.auroraTheme.displayName})" to { openThemeMenu() },
                "Aurora Motion: $motionLabel" to {
                    prefs.auroraMotionEnabled = !prefs.auroraMotionEnabled
                    backdrop.setMotionEnabled(prefs.auroraMotionEnabled)
                    Toast.makeText(this, "Aurora Motion: ${if (prefs.auroraMotionEnabled) "Hardware Drift" else "Static (0% Idle GPU)"}", Toast.LENGTH_SHORT).show()
                },
                "Wallpaper / Video Loop (${prefs.wallpaperMode.id.uppercase(Locale.US)})" to { openWallpaperMenu() },
                "Rename TV Brand & Glow (${prefs.brandTopLeft} / ${prefs.brandCenterAurora})" to {
                    ManageDialogs.showBrandSetupDialog(this, prefs, isFirstRun = false) {
                        applySavedCustomization()
                    }
                },
                "Sound Effects: $soundLabel" to {
                    prefs.soundEnabled = !prefs.soundEnabled
                    if (prefs.soundEnabled) sound.playConfirm()
                    Toast.makeText(this, "Sound Effects ${if (prefs.soundEnabled) "ON" else "OFF"}", Toast.LENGTH_SHORT).show()
                },
                "Idle Screensaver: $ssLabel" to { openScreensaverMenu() },
                "System Stats Pill on Home: $pillLabel" to {
                    prefs.showStatsPill = !prefs.showStatsPill
                    syncStatsPillLoop()
                },
                updateMenuLabel() to { handleUpdateMenuClick() },
                "Replay \"${prefs.splashGreeting}\" Splash" to { playMiracleSplash() },
                "Android TV System Settings" to { QuickActions.openTvSettings(this) }
            )
        )
    }

    private fun openThemeMenu() {
        val items = AuroraTheme.entries.map { theme ->
            val mark = if (theme == prefs.auroraTheme) "✓  " else ""
            "$mark${theme.displayName}" to {
                prefs.auroraTheme = theme
                prefs.clearWallpaper()
                backdrop.applyTheme(theme)
                backdrop.applyWallpaper(WallpaperMode.SHADER, "")
                sound.playConfirm()
            }
        }
        QuickActions.showGlassMenu(this, "Aurora Shader Theme", "GPU GLSL Plasma Presets", items)
    }

    private fun openWallpaperMenu() {
        QuickActions.showGlassMenu(
            context = this,
            title = "Wallpaper & Video Loop",
            subtitle = "Choose pure GLSL Aurora or local TV media",
            items = listOf(
                "Pure GLSL Shader Aurora (Default)" to {
                    prefs.clearWallpaper()
                    backdrop.applyWallpaper(WallpaperMode.SHADER, "")
                    sound.playConfirm()
                },
                "Pick Local Photo (.jpg / .png)" to {
                    ManageDialogs.showLocalMediaPicker(
                        context = this,
                        title = "Select Photo Wallpaper",
                        extensions = setOf("jpg", "jpeg", "png", "webp"),
                        onPickSystemFile = { launchSystemPicker("image/*", REQ_PICK_WALLPAPER_IMAGE) },
                        onPickedPath = { path ->
                            prefs.wallpaperMode = WallpaperMode.IMAGE
                            prefs.wallpaperSource = path
                            backdrop.applyWallpaper(WallpaperMode.IMAGE, path)
                        }
                    )
                },
                "Pick Local Video Loop (.mp4 / .mkv)" to {
                    ManageDialogs.showLocalMediaPicker(
                        context = this,
                        title = "Select Looping Video",
                        extensions = setOf("mp4", "mkv", "webm"),
                        onPickSystemFile = { launchSystemPicker("video/*", REQ_PICK_WALLPAPER_VIDEO) },
                        onPickedPath = { path ->
                            prefs.wallpaperMode = WallpaperMode.VIDEO
                            prefs.wallpaperSource = path
                            backdrop.applyWallpaper(WallpaperMode.VIDEO, path)
                        }
                    )
                }
            )
        )
    }

    private fun openScreensaverMenu() {
        val options = listOf(0 to "Off", 60 to "1 minute", 120 to "2 minutes", 300 to "5 minutes")
        val items = options.map { (sec, label) ->
            val mark = if (prefs.screensaverTimeoutSec == sec) "✓  " else ""
            "$mark$label" to {
                prefs.screensaverTimeoutSec = sec
                resetIdleTimer()
                Toast.makeText(this, "Screensaver: $label", Toast.LENGTH_SHORT).show()
            }
        }
        QuickActions.showGlassMenu(
            this,
            "Idle Screensaver",
            "Fades dock and floats clock over breathing aurora",
            items + listOf("Preview Screensaver Now" to { enterScreensaver() })
        )
    }

    private fun pickCustomBanner(packageName: String) {
        pendingBannerTargetPkg = packageName
        ManageDialogs.showLocalMediaPicker(
            context = this,
            title = "Select Custom App Banner",
            extensions = setOf("jpg", "jpeg", "png", "webp"),
            onPickSystemFile = { launchSystemPicker("image/*", REQ_PICK_APP_BANNER) },
            onPickedPath = { path ->
                if (store.saveCustomBannerFromSource(packageName, path)) {
                    refreshApps()
                    Toast.makeText(this, "Custom banner applied", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Could not load image", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    @Suppress("DEPRECATION")
    private fun launchSystemPicker(mime: String, requestCode: Int) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mime
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        runCatching {
            startActivityForResult(intent, requestCode)
        }.onFailure {
            Toast.makeText(
                this,
                "TV has no file picker app — copy media into TV Download folder and select it directly",
                Toast.LENGTH_LONG
            ).show()
        }
    }


    // --- GitHub Releases Updater ---

    private fun updateMenuLabel(): String {
        val rel = availableRelease
        return if (rel != null) {
            "⬇ Install Update (${rel.tagName})"
        } else {
            "Check for Updates (v${updater.currentVersionName()})"
        }
    }

    private fun runSilentUpdateCheck() {
        mainHandler.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            updater.checkForUpdate(silent = true) { release, _ ->
                if (release != null) {
                    availableRelease = release
                    Toast.makeText(
                        this,
                        "ANS ${release.tagName} available — open Settings to update",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }, 5500L)
    }

    private fun handleUpdateMenuClick() {
        val cached = availableRelease
        if (cached != null) {
            showUpdatePrompt(cached)
            return
        }
        Toast.makeText(this, "Checking GitHub Releases...", Toast.LENGTH_SHORT).show()
        updater.checkForUpdate(silent = false) { release, msg ->
            if (release != null) {
                availableRelease = release
                showUpdatePrompt(release)
            } else if (!msg.isNullOrBlank()) {
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showUpdatePrompt(release: ReleaseInfo) {
        val sub = release.notes.ifBlank { "New signed release ready (${release.apkName})" }
        QuickActions.showGlassMenu(
            context = this,
            title = "Update Available: ${release.tagName}",
            subtitle = sub,
            items = listOf(
                "Download & Install ${release.tagName}" to {
                    updater.downloadAndInstall(release) { status ->
                        Toast.makeText(this, status, Toast.LENGTH_LONG).show()
                    }
                },
                "Later" to {}
            )
        )
    }

    private fun updateClock() {
        val now = Date()
        clockView.text = clockFormat.format(now).uppercase(Locale.US)
        screensaverTime.text = ssTimeFormat.format(now)
        screensaverDate.text = ssDateFormat.format(now).uppercase(Locale.US)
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
        private const val REQ_PICK_WALLPAPER_IMAGE = 901
        private const val REQ_PICK_WALLPAPER_VIDEO = 902
        private const val REQ_PICK_APP_BANNER = 903
    }
}
