import com.google.protobuf.gradle.*
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.protobuf")
}

android {
    namespace = "org.gridfield.app"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "org.gridfield.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "1.4"
    }

    buildFeatures { buildConfig = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Robolectric tests read the manifest and the bundled parcel sources.
    testOptions { unitTests { isIncludeAndroidResources = true } }

    lint {
        // The interface is English only and builds its text in code, so there
        // are no string resources for this check to point at.
        disable += "SetTextI18n"
        // Style suggestions for core-ktx helpers, which is not a direct dependency.
        disable += "UseKtx"
    }
}

kotlin {
    compilerOptions { jvmTarget = JvmTarget.JVM_17 }
}

dependencies {
    implementation("androidx.activity:activity-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    implementation("mil.nga.mgrs:mgrs-android:2.2.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.locationtech.jts:jts-core:1.20.0")
    implementation("com.google.protobuf:protobuf-javalite:3.25.8")

    testImplementation("junit:junit:4.13.2")
    // The android.jar used by local unit tests only stubs org.json.
    testImplementation("org.json:json:20261213")
    testImplementation("org.robolectric:robolectric:4.18.1")
}

protobuf {
    protoc { artifact = "com.google.protobuf:protoc:3.25.8" }
    generateProtoTasks {
        all().configureEach {
            builtins {
                maybeCreate("java").option("lite")
            }
        }
    }
}
