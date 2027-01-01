// Top-level build file where you can add configuration options common to all sub-projects/modules.
// Firebase needs a newer Kotlin version
buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.20")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    id("com.google.gms.google-services") version "4.6.0" apply false
}