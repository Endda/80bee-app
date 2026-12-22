package com.eightbee.app

import androidx.test.platform.app.InstrumentationRegistry

/**
 * Changes the device's own font size, which reaches dialogs too (a Compose density override doesn't).
 * Set it before the activity starts, and call [restore] when done.
 */
object DeviceFontScale {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var original: String? = null

    fun set(scale: Float) {
        if (original == null) original = deviceShell("settings get system font_scale")
        deviceShell("settings put system font_scale $scale")
        val deadline = System.currentTimeMillis() + 10_000
        while (instrumentation.targetContext.applicationContext.resources.configuration.fontScale != scale) {
            check(System.currentTimeMillis() < deadline) { "Font scale didn't change to $scale" }
            Thread.sleep(50)
        }
    }

    fun restore() {
        when (original) {
            null -> return
            "null" -> deviceShell("settings delete system font_scale")
            else -> deviceShell("settings put system font_scale $original")
        }
    }
}
