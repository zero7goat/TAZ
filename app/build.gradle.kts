import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.zero7goat.taz"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        // DO NOT CHANGE: a different application id installs as a separate app and cannot update TAZ.
        applicationId = "com.zero7goat.taz"
        minSdk = 26
        targetSdk = 37
        versionCode = 13
        versionName = "2.9"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Release signing reads keystore.properties (git-ignored). Without it, the release build is unsigned.
    val keystoreProps = Properties().apply {
        val file = rootProject.file("keystore.properties")
        if (file.exists()) file.inputStream().use { load(it) }
    }
    signingConfigs {
        if (!keystoreProps.isEmpty) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            // R8 shrinks and optimises the release build. Without it Compose runs unoptimised and scrolls slower.
            optimization {
                enable = true
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
    packaging {
        // Tables for post-quantum signatures, pulled in by the PDF library and never used.
        resources.excludes += "org/bouncycastle/pqc/**"
        // 32-bit x86 phones are long gone; there TAZ works without reading text in photos.
        jniLibs.excludes += setOf("lib/x86/libtesseract.so", "lib/x86/libleptonica.so", "lib/x86/libjpeg.so", "lib/x86/libpngx.so")
    }
    // Exported Room schemas, so instrumented migration tests can open an older database version.
    sourceSets {
        getByName("androidTest").assets.directories.add("$projectDir/schemas")
    }
}

// Room exports its schema JSON here on every build. Commit the files in app/schemas
// to version control: they are the reference for migrations and migration tests.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    // Writes the user-initiated .xlsx export (pure Java, streams rows, no network access).
    implementation(libs.fastexcel)
    // Two-factor QR codes are read on the device: CameraX shows the camera, ZXing decodes the code.
    // Neither needs network access.
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.camera.video)
    implementation(libs.zxing.core)
    // On-device OCR for "search inside files". No network use.
    implementation(libs.tesseract4android)
    // Reads PDF text, joins and reorders pages, and places signatures without re-drawing pages. No network use.
    implementation(libs.pdfbox.android)
    // Autofill suggestions shown in the keyboard strip (Android 11+).
    implementation(libs.androidx.autofill)
    // Scheduled automatic backups and reminders, run on the device (no network).
    implementation(libs.androidx.work.runtime)
    // Passkeys: TAZ as an Android 14+ credential provider. Keys are made and used on the device.
    implementation(libs.androidx.credentials)
    testImplementation(libs.junit)
    // Android's org.json is only a stub in local unit tests; the backup format code uses it.
    testImplementation(libs.org.json)
    // Runs the real v5 to v6 migration SQL against an in-memory SQLite database on the JVM.
    testImplementation(libs.sqlite.jdbc)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.room.testing)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
