package com.mapcontrol.launcher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhonePriorityGateTest {
    @Test fun runsOnlyWhenLauncherModeAndPrefAreOn() {
        assertTrue(PhonePriorityGate.allowed(launcherMode = true, prefOn = true))
        assertFalse(PhonePriorityGate.allowed(launcherMode = false, prefOn = true))
        assertFalse(PhonePriorityGate.allowed(launcherMode = true, prefOn = false))
        assertFalse(PhonePriorityGate.allowed(launcherMode = false, prefOn = false))
    }

    @Test fun staysOffWhileYieldingToProjection() {
        assertFalse(PhonePriorityGate.allowed(launcherMode = true, prefOn = true, yieldToProjection = true))
        assertTrue(PhonePriorityGate.allowed(launcherMode = true, prefOn = true, yieldToProjection = false))
    }

    @Test fun yieldsOnlyWhenPrefOnAndProjectionConnected() {
        assertTrue(ProjectionCallPolicy.yieldToProjection(prefOn = true, projectionConnected = true))
        assertFalse(ProjectionCallPolicy.yieldToProjection(prefOn = true, projectionConnected = false))
        assertFalse(ProjectionCallPolicy.yieldToProjection(prefOn = false, projectionConnected = true))
    }
}
