import com.google.protobuf.gradle.*

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.protobuf")
}

android {
    namespace = "org.gridfield.app"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "org.gridfield.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "1.3"
    }

    buildFeatures { buildConfig = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    // Robolectric tests read the manifest and the bundled parcel sources.
    testOptions { unitTests { isIncludeAndroidResources = true } }

    lint {
        // The interface is English only and builds its text in code, so there
        // are no string resources for this check to point at.
        disable += "SetTextI18n"
    }
}

dependencies {
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    implementation("mil.nga.mgrs:mgrs-android:2.2.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.locationtech.jts:jts-core:1.20.0")
    implementation("com.google.protobuf:protobuf-javalite:3.25.8")

    testImplementation("junit:junit:4.13.2")
    // The android.jar used by local unit tests only stubs org.json.
    testImplementation("org.json:json:20250517")
    testImplementation("org.robolectric:robolectric:4.14.1")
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
