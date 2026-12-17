plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.ash.asciiwall"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ash.asciiwall"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "2.0.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Signed with the debug key so `assembleRelease` also gives an
            // installable APK without any keystore setup.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { test ->
                test.maxHeapSize = "3g"
                // Always write the PNGs into <repo>/screenshots, so a plain
                // `./gradlew test` gives pictures to look at.
                val shots = rootProject.layout.projectDirectory.dir("screenshots").asFile.absolutePath
                test.systemProperty("roborazzi.output.dir", shots)
                test.systemProperty("shot.dir", shots)
                test.systemProperty("roborazzi.test.record", "true")
                test.systemProperty("robolectric.logging", "stdout")
                test.testLogging {
                    showStandardStreams = true
                    events("passed", "failed", "skipped")
                }
            }
        }
    }
}

dependencies {
    // FileProvider comes from AndroidX core; everything else is platform APIs.
    implementation("androidx.core:core:1.13.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.17")
    // 1.32.x is the newest Roborazzi built with Kotlin 2.0 metadata, which is
    // what this project's Kotlin plugin (2.0.21) can read.
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.32.2")
}
