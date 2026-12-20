import com.google.protobuf.gradle.*
import java.util.Properties

plugins {
    id("com.android.application")
    id("com.google.protobuf")
}

// Release signing is configured only where keystore.properties exists. The file
// and the keystore it names are never committed, so CI and fresh checkouts can
// still build and test the debug variant.
val keystoreFile = rootProject.file("keystore.properties")
val keystore = Properties().apply { if (keystoreFile.isFile) keystoreFile.inputStream().use(::load) }

android {
    namespace = "org.gridfield.app"
    compileSdk = 37
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "org.gridfield.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 15
        versionName = "1.11.1"
    }

    signingConfigs {
        if (keystoreFile.isFile) {
            create("release") {
                storeFile = file(keystore.getProperty("storeFile"))
                storePassword = keystore.getProperty("storePassword")
                keyAlias = keystore.getProperty("keyAlias")
                keyPassword = keystore.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // Without a keystore the release variant still assembles, unsigned.
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = false
        }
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
        // Reported against the keep rules shipped inside mgrs-android, which
        // this project cannot change. The build ignores the option it flags.
        disable += "GlobalOptionInConsumerRules"
    }
}

dependencies {
    implementation("androidx.activity:activity-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    implementation("mil.nga.mgrs:mgrs-android:2.2.3")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.locationtech.jts:jts-core:1.20.0")
    implementation("com.google.protobuf:protobuf-javalite:4.37.1")

    testImplementation("junit:junit:4.13.2")
    // The android.jar used by local unit tests only stubs org.json.
    testImplementation("org.json:json:20261213")
    testImplementation("org.robolectric:robolectric:4.18.1")
}

protobuf {
    protoc { artifact = "com.google.protobuf:protoc:4.37.1" }
    generateProtoTasks {
        all().configureEach {
            builtins {
                maybeCreate("java").option("lite")
            }
        }
    }
}
