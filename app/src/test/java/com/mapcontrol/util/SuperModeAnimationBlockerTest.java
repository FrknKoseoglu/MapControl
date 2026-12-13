package com.mapcontrol.util;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.accessibility.AccessibilityEvent;

import org.junit.Test;

public class SuperModeAnimationBlockerTest {

    @Test
    public void relevantEvents_onlyOemPackageOrWindowListChanges() {
        String oem = SuperModeAnimationBlocker.OEM_PACKAGE;
        assertTrue(SuperModeAnimationBlocker.isRelevantEvent(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, oem));
        assertTrue(SuperModeAnimationBlocker.isRelevantEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED, oem));
        assertTrue(SuperModeAnimationBlocker.isRelevantEvent(AccessibilityEvent.TYPE_WINDOWS_CHANGED, null));
        assertTrue(SuperModeAnimationBlocker.isRelevantEvent(AccessibilityEvent.TYPE_WINDOWS_CHANGED, oem));

        assertFalse(SuperModeAnimationBlocker.isRelevantEvent(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, "com.mapcontrol"));
        assertFalse(SuperModeAnimationBlocker.isRelevantEvent(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, null));
        assertFalse(SuperModeAnimationBlocker.isRelevantEvent(AccessibilityEvent.TYPE_WINDOWS_CHANGED, "ru.yandex.yandexmaps"));
        assertFalse(SuperModeAnimationBlocker.isRelevantEvent(AccessibilityEvent.TYPE_VIEW_CLICKED, oem));
    }

    @Test
    public void dialogSignature_needsVideoOrBackWithItems() {
        assertTrue(SuperModeAnimationBlocker.isDialogSignature(true, false, false));
        assertTrue(SuperModeAnimationBlocker.isDialogSignature(false, true, true));
        assertFalse(SuperModeAnimationBlocker.isDialogSignature(false, true, false));
        assertFalse(SuperModeAnimationBlocker.isDialogSignature(false, false, true));
        assertFalse(SuperModeAnimationBlocker.isDialogSignature(false, false, false));
    }

    @Test
    public void classNameHint_matchesOnlyDriveModeDialog() {
        assertTrue(SuperModeAnimationBlocker.isDialogClassName(
                "com.desaysv.vehiclesetting.ui.dialog.DriveModeDialog$VideoContainer"));
        assertFalse(SuperModeAnimationBlocker.isDialogClassName("com.desaysv.vehiclesetting.ui.activity.SettingActivity"));
        assertFalse(SuperModeAnimationBlocker.isDialogClassName(null));
    }
}
