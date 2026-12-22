package com.eightbee.app

import android.accessibilityservice.AccessibilityService
import android.service.notification.NotificationListenerService
import android.view.accessibility.AccessibilityEvent

/** Something for Privacy Check to find. */
class TestScreenReader : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit
}

/** Something for Privacy Check to find. */
class TestNotificationReader : NotificationListenerService()
