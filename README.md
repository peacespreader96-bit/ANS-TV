# ANS — Ultra-Fast Android TV Launcher (KHANS Edition)

Zero-dependency, zero-ad, pure Kotlin Android TV launcher engineered for 2 GB RAM Redmi / Mi Smart TVs.

## Highlights
- **Zero third-party runtime dependencies:** No Compose, no Glide, no Room, no internet permission (~250 KB APK, ~15–20 MB RAM).
- **Live Moving KHANS Aurora:** 60 FPS GPU-accelerated `AuroraView` with dynamic focus-color morphing; auto-pauses in background (0% CPU/GPU while streaming).
- **Miracle "Welcome Boss" Splash:** Plays once on cold boot (instant 0 ms Home return afterward; replayable from Settings).
- **Minimal Top Bar:** Only **ANS** wordmark + **Day · Date · Time** + **Wi-Fi** + **Settings**.
- **Full App Control (down to 1 app):** Long-press **OK** on any tile to hide/reorder, or open **Settings → Manage Apps** to pick exactly which TV & sideloaded apps appear.

## Making ANS your default TV launcher
1. Install the APK on your Redmi TV (via Send Files to TV or ADB).
2. Open **ANS** once to confirm your apps appear.
3. Freeze `com.google.android.tvlauncher` and `com.mitv.tvhome.atv` in **GEMFREEZE** (under the **Caution** tab), then press **Home** on your remote.
