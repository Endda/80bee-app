package com.eightbee.app

import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Base64

/** Runs a command as the shell user, like 80bee does over ADB. */
fun deviceShell(command: String): String {
    // executeShellCommand splits at spaces and knows no quotes, so the command goes to `sh` as one encoded word.
    val encoded = Base64.getEncoder().encodeToString(command.toByteArray())
    val output = InstrumentationRegistry.getInstrumentation().uiAutomation
        .executeShellCommand("sh -c echo\${IFS}$encoded|base64\${IFS}-d|sh")
    return ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes().decodeToString() }.trim()
}
