plugins {
    id("com.android.application")
}

android {
    namespace = "org.skin4242.following"
    compileSdk = 37
    enableKotlin = false

    defaultConfig {
        applicationId = "org.skin4242.following"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            // Installs next to the real app. It serves made-up pages from its
            // own assets and never contacts Instagram (see src/debug).
            applicationIdSuffix = ".debug"
        }
        release {
            // Left unsigned on purpose: the signing key never enters the
            // repository or GitHub Actions. See docs/BUILDING.md.
            optimization {
                enable = true
            }
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = true
        warningsAsErrors = true
        checkReleaseBuilds = true
        // "A newer version exists" must not turn a green build red by itself.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }

    dependenciesInfo {
        includeInApk = false
    }
}

dependencies {
    implementation("androidx.webkit:webkit:1.18.0")

    testImplementation("junit:junit:4.13.2")

    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
