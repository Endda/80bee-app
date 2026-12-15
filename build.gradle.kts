plugins {
    id("com.android.application") version "9.2.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false
}

// Shared by :app and :libadb; the two must stay in step.
extra["bouncyCastleVersion"] = "1.87"
