// Shared configuration for every E8 variant module (same toolchain and versions as android/app).
apply(plugin = "org.jetbrains.kotlinx.binary-compatibility-validator")

val coroutinesVersion by extra("1.10.2")
val hivemqVersion by extra("1.3.7")
val matterDemoSdkVersion by extra("1.0")

subprojects {
    apply(plugin = "com.android.library")
    apply(plugin = "org.jetbrains.kotlin.android")
    extensions.configure<com.android.build.gradle.LibraryExtension> {
        namespace = "e8." + project.name.replace("-", ".")
        compileSdk = 36
        defaultConfig { minSdk = 27 }
        compileOptions {
            sourceCompatibility = JavaVersion.VERSION_17
            targetCompatibility = JavaVersion.VERSION_17
        }
        testOptions { unitTests.isReturnDefaultValues = true }
    }
    extensions.configure<org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension> {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    dependencies {
        "implementation"("org.jetbrains.kotlinx:kotlinx-coroutines-android:$coroutinesVersion")
        "testImplementation"("junit:junit:4.13.2")
        "testImplementation"("org.jetbrains.kotlinx:kotlinx-coroutines-test:$coroutinesVersion")
        // android.jar's org.json is a stub on the JVM; tests use the real implementation.
        "testImplementation"("org.json:json:20240303")
    }
}
