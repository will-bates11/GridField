buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        // The Android Gradle Plugin compiles Kotlin itself. This pins the
        // compiler version it uses.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.3.21")
    }
}

plugins {
    id("com.android.application") version "9.5.3" apply false
    id("com.google.protobuf") version "0.10.1" apply false
}