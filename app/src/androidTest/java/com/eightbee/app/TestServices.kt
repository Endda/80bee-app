package com.eightbee.app

import android.accessibilityservice.AccessibilityService
import android.service.notification.NotificationListenerService
import android.telecom.Call
import android.telecom.CallScreeningService
import android.view.accessibility.AccessibilityEvent

/** Something for Privacy Check to find. */
class TestScreenReader : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit
}

/** Something for Privacy Check to find. */
class TestNotificationReader : NotificationListenerService()

/** Something for Default Apps to choose. */
class TestCallScreening : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) = Unit
}
