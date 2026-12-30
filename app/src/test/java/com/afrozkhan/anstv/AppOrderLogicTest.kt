package com.afrozkhan.anstv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppOrderLogicTest {

    @Test
    fun keepsSingleVisibleAppCleanly() {
        val all = listOf("com.youtube", "com.vlc", "com.stremio")
        val labels = mapOf("com.youtube" to "YouTube", "com.vlc" to "VLC", "com.stremio" to "Stremio")
        val visible = AppOrderLogic.computeOrderedApps(
            allPackageNames = all,
            labelsByPkg = labels,
            savedOrder = emptyList(),
            hiddenSet = setOf("com.youtube", "com.vlc")
        )
        assertEquals(listOf("com.stremio"), visible)
    }

    @Test
    fun preservesCustomOrderAndMovesTilesSafely() {
        val order = listOf("com.a", "com.b", "com.c")
        assertEquals(listOf("com.b", "com.a", "com.c"), AppOrderLogic.movePackage(order, "com.b", -1))
        assertEquals(listOf("com.a", "com.c", "com.b"), AppOrderLogic.movePackage(order, "com.b", +1))
        assertEquals(order, AppOrderLogic.movePackage(order, "com.a", -1))
        assertEquals(order, AppOrderLogic.movePackage(order, "com.c", +1))
    }

    @Test
    fun resolvesAuroraThemesAndWallpaperModesSafely() {
        assertEquals(AuroraTheme.PRISMATIC, AuroraTheme.fromId("unknown"))
        assertEquals(AuroraTheme.ROYAL_GOLD, AuroraTheme.fromId("royal_gold"))
        assertEquals(WallpaperMode.SHADER, WallpaperMode.fromId(null))
        assertEquals(WallpaperMode.VIDEO, WallpaperMode.fromId("video"))
    }

    @Test
    fun comparesReleaseVersionsCorrectly() {
        assertTrue(VersionCompare.isNewer("v2.0.1", "2.0.0"))
        assertTrue(VersionCompare.isNewer("v2.1.0", "2.0.9"))
        assertTrue(VersionCompare.isNewer("3.0.0", "2.9.9"))
        assertFalse(VersionCompare.isNewer("v2.0.0", "2.0.0"))
        assertFalse(VersionCompare.isNewer("v1.9.9", "2.0.0"))
    }
}
