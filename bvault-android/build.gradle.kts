plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
}

// Milestone gate (docs/android/milestones.md): every unit test, lint and a debug build.
tasks.register("verify") {
    group = "verification"
    description = "Runs all unit tests (JVM + Robolectric), lint and assembles the debug APK."
    dependsOn(
        ":engine:test",
        ":core:testDebugUnitTest",
        ":app:testDebugUnitTest",
        ":core:lintDebug",
        ":app:lintDebug",
        ":app:assembleDebug",
    )
}
