// E8 (RQ3) complexity / change-effort variants. Standalone build: NOT part of the app or the
// hardware build. Build with the app's wrapper:  android/gradlew -p variants/e8 build
pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
}
plugins {
    id("com.android.library") version "9.0.1" apply false
    id("org.jetbrains.kotlin.android") version "2.3.20" apply false
    // Public API surface (E8 metric): apiDump writes <module>/api/<module>.api.
    id("org.jetbrains.kotlinx.binary-compatibility-validator") version "0.18.1" apply false
}
rootProject.name = "e8-variants"
include(":a-ble", ":a-mqtt", ":a-matter", ":a-stub", ":b-multipath", ":c-abstraction")
