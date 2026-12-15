// Vendored libadb-android (wireless debugging pairing and TLS). See README.md for origin and changes.
plugins {
    id("com.android.library")
}

android {
    namespace = "io.github.muntashirakon.adb"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.annotation:annotation:1.9.1")
    // Pure-Java crypto and TLS 1.3 (replaces upstream's Conscrypt, which added ~11 MB of native code).
    implementation("org.bouncycastle:bcprov-jdk15to18:${rootProject.extra["bouncyCastleVersion"]}")
    implementation("org.bouncycastle:bctls-jdk15to18:${rootProject.extra["bouncyCastleVersion"]}")
    // SPAKE2 for pairing: a JNI wrapper around BoringSSL's own SPAKE2 code (about 30 KB per ABI). LGPL-3.0.
    implementation("com.github.MuntashirAkon.spake2-java:spake2-android:2.2.1")

    testImplementation("junit:junit:4.13.2")
}
