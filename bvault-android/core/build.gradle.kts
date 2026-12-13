plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.beatvault.core"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
        // The CLI's registration with Google, from its own files: they are not in the
        // repository, and without them the app can't ask for the user's playlists.
        // It ends up inside the app, as Google expects of installed ones, but that
        // is a reason not to publish APKs built with it.
        buildConfigField("String", "GOOGLE_CLIENT_ID", googleCredential("gdrive_client_id.txt"))
        buildConfigField("String", "GOOGLE_CLIENT_SECRET", googleCredential("gdrive_client_secret.txt"))
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }
}

fun googleCredential(name: String): String =
    "\"" + providers.fileContents(rootProject.layout.projectDirectory.file("../bvault-app/crates/bvault-cli/$name"))
        .asText.getOrElse("").trim() + "\""

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(project(":engine"))

    api(libs.kotlinx.coroutines.android)
    api(libs.kotlinx.serialization.json)
    api(libs.okhttp)
    implementation(libs.androidx.core.ktx)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    api(libs.datastore)
    implementation(libs.tink.android)
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
}
