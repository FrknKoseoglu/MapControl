package com.mapcontrol.dvr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MirrorViewTest {

    private val aspect = 640f / 400f

    private fun uv(v: MirrorView, side: TurnSide, u: Float, w: Float): Pair<Float, Float> {
        val p = MirrorView.sourceUv(v.pack(side), u, w, aspect)
        assertNotNull(p)
        return p!!
    }

    @Test fun noRotationLooksAtLensCenter() {
        val p = uv(MirrorView(0, 0, 0, 70), TurnSide.RIGHT, 0.5f, 0.5f)
        assertEquals(MirrorView.CENTER_X / MirrorView.FRAME_W, p.first, 1e-4f)
        assertEquals(MirrorView.CENTER_Y / MirrorView.FRAME_H, p.second, 1e-4f)
    }

    /** Beklenen değerler bağımsız Python prototipinden (mirror_view.py, videoda denenen ayar). */
    @Test fun defaultsMatchPrototype() {
        val v = MirrorView()
        val cases = listOf(
            Triple(TurnSide.LEFT, 0.5f to 0.5f, 0.20318f to 0.39140f),
            Triple(TurnSide.LEFT, 0.1f to 0.2f, 0.33569f to 0.18649f),
            Triple(TurnSide.LEFT, 0.9f to 0.8f, 0.11963f to 0.66940f),
            Triple(TurnSide.RIGHT, 0.5f to 0.5f, 0.77642f to 0.26249f),
            Triple(TurnSide.RIGHT, 0.1f to 0.2f, 0.93617f to 0.20780f),
            Triple(TurnSide.RIGHT, 0.9f to 0.8f, 0.62132f to 0.34009f),
        )
        for ((side, out, src) in cases) {
            val p = uv(v, side, out.first, out.second)
            assertEquals("$side $out x", src.first, p.first, 1e-3f)
            assertEquals("$side $out y", src.second, p.second, 1e-3f)
        }
    }

    @Test fun leftLooksTowardImageLeftRightTowardImageRight() {
        val v = MirrorView(60, 0, 0, 60)
        assertTrue(uv(v, TurnSide.LEFT, 0.5f, 0.5f).first < 0.5f)
        assertTrue(uv(v, TurnSide.RIGHT, 0.5f, 0.5f).first > 0.5f)
    }

    @Test fun mirrorFlipsHorizontally() {
        // Döndürme yokken çıkışın solu kaynağın sağından gelir (ayna).
        val v = MirrorView(0, 0, 0, 70)
        assertTrue(uv(v, TurnSide.RIGHT, 0.1f, 0.5f).first > 0.5f)
    }

    @Test fun outsideLensIsNull() {
        // Lens yarı açısının (95°) ötesine bakan ışın: kenarda siyah.
        val p = MirrorView(90, 0, 0, MirrorView.FOV_MAX).pack(TurnSide.RIGHT)
        assertNull(MirrorView.sourceUv(p, 0.0f, 0.5f, aspect))
    }

    @Test fun valuesAreClamped() {
        val a = MirrorView(500, -50, 99, 5).pack(TurnSide.RIGHT)
        val b = MirrorView(MirrorView.YAW_MAX, MirrorView.PITCH_MIN, MirrorView.ROLL_MAX, MirrorView.FOV_MIN).pack(TurnSide.RIGHT)
        assertTrue(a.contentEquals(b))
    }

    @Test fun sideDefaultsAreWithinRangesAndDiffer() {
        for (side in TurnSide.values()) {
            val d = MirrorView.defaultFor(side)
            assertTrue(d.yawDeg in MirrorView.YAW_MIN..MirrorView.YAW_MAX)
            assertTrue(d.pitchDeg in MirrorView.PITCH_MIN..MirrorView.PITCH_MAX)
            assertTrue(d.rollDeg in MirrorView.ROLL_MIN..MirrorView.ROLL_MAX)
            assertTrue(d.fovDeg in MirrorView.FOV_MIN..MirrorView.FOV_MAX)
            assertNotNull(MirrorView.sourceUv(d.pack(side), 0.5f, 0.5f, 16f / 9f))
        }
        assertTrue(MirrorView.LEFT_DEFAULT != MirrorView.RIGHT_DEFAULT)
    }
}

class RearViewTest {

    @Test fun windowSitsBottomCenter() {
        val r = RearView(sizePct = 26, bottomPct = 3).rect(1920, 720)
        assertEquals(499, r.w) // %26
        assertEquals((499 / RearView.ASPECT).toInt(), r.h)
        assertEquals((1920 - 499) / 2, r.x)
        assertEquals((720 - r.h - 720 * 3 / 100f).toInt(), r.y)
    }

    @Test fun lookingStraightBackMapsToLensCenterColumn() {
        // Yukarı bakış 0: pencere ortası lens merkezine düşer.
        val p = MirrorView.sourceUv(RearView(pitchDeg = 0).pack(), 0.5f, 0.5f, RearView.ASPECT)!!
        assertEquals(MirrorView.CENTER_X / MirrorView.FRAME_W, p.first, 1e-4f)
        assertEquals(MirrorView.CENTER_Y / MirrorView.FRAME_H, p.second, 1e-4f)
    }

    @Test fun pitchUpMovesTowardTopOfFrame() {
        val p = MirrorView.sourceUv(RearView(pitchDeg = 30).pack(), 0.5f, 0.5f, RearView.ASPECT)!!
        assertTrue(p.second < MirrorView.CENTER_Y / MirrorView.FRAME_H)
    }

    @Test fun bottomEdgeStaysAwayFromPlate() {
        // Varsayılanda pencerenin alt kenarı lens merkezinin altına en fazla ~%35 iner (plaka kare altında, ~%45+).
        val p = MirrorView.sourceUv(RearView().pack(), 0.5f, 1f, RearView.ASPECT)!!
        assertTrue("alt kenar v=${p.second}", p.second < 0.80f)
    }
}
