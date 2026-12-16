package com.mapcontrol.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbeddedAppsTest {
    private val own = "com.mapcontrol"
    private val selected = setOf("com.google.android.projection.gearhead", "ru.yandex.yandexmaps")

    @Test fun parseDropsEmptyAndDuplicates() {
        assertEquals(setOf("a", "b"), EmbeddedApps.parse("a||b|a| "))
        assertTrue(EmbeddedApps.parse(null).isEmpty())
        assertTrue(EmbeddedApps.parse("").isEmpty())
    }

    @Test fun encodeRoundTrips() {
        val set = linkedSetOf("a", "b.c")
        assertEquals(set, EmbeddedApps.parse(EmbeddedApps.encode(set)))
    }

    @Test fun toggleAddsAndRemoves() {
        assertEquals(setOf("a", "b"), EmbeddedApps.toggle(setOf("a"), "b"))
        assertEquals(setOf("a"), EmbeddedApps.toggle(setOf("a", "b"), "b"))
    }

    @Test fun selectedAppWindowShowsBar() {
        assertEquals(true, EmbeddedBarPolicy.decide("ru.yandex.yandexmaps", own, appWindow = true, launcherMode = true, selected = selected))
    }

    @Test fun otherAppAndOwnPackageHideBar() {
        assertEquals(false, EmbeddedBarPolicy.decide("com.android.settings", own, true, true, selected))
        assertEquals(false, EmbeddedBarPolicy.decide(own, own, true, true, selected))
    }

    @Test fun nonAppWindowKeepsState() {
        assertNull(EmbeddedBarPolicy.decide("com.android.inputmethod.latin", own, appWindow = false, launcherMode = true, selected = selected))
    }

    @Test fun launcherModeOffOrEmptySelectionAlwaysHides() {
        assertEquals(false, EmbeddedBarPolicy.decide("ru.yandex.yandexmaps", own, true, launcherMode = false, selected = selected))
        assertEquals(false, EmbeddedBarPolicy.decide("ru.yandex.yandexmaps", own, false, true, emptySet()))
    }

    @Test fun heightFollowsNavBarElseFallback() {
        assertEquals(105, EmbeddedBarPolicy.heightPx(105, 104))
        assertEquals(104, EmbeddedBarPolicy.heightPx(0, 104))
    }

    @Test fun scaleShrinksButNeverGrows() {
        assertEquals(1f, EmbeddedBarPolicy.scale(120, 88), 0f)
        assertEquals(0.75f, EmbeddedBarPolicy.scale(66, 88), 0.001f)
        assertEquals(EmbeddedBarPolicy.MIN_SCALE, EmbeddedBarPolicy.scale(10, 88), 0f)
        assertFalse(EmbeddedBarPolicy.scale(0, 88) < 1f)
    }
}
