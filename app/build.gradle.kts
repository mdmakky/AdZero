plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}

android {
    namespace = "app.adzero"
    compileSdk {
        version = release(AndroidVersions.COMPILE) {
            minorApiLevel = AndroidVersions.COMPILE_MINOR
        }
    }

    defaultConfig {
        applicationId = "app.adzero"
        minSdk = AndroidVersions.MIN
        targetSdk = AndroidVersions.TARGET
        versionCode = 5000
        versionName = "0.5.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // libadzfwd (:firewall) is built for these two only. Without this filter, libraries from
        // dependencies would add armeabi-v7a and x86 folders and a 32-bit phone could install an app
        // that cannot load its firewall engine.
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }
    // Release signing comes from the environment only (docs/m5/release-guide.md). The key and its
    // passwords never enter the repository. Without ADZERO_KEYSTORE the release stays unsigned, as
    // testing/bench.sh and testing/dns-latency.sh expect; with it, every other variable is required.
    val releaseKeystore = providers.environmentVariable("ADZERO_KEYSTORE").orNull
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = providers.environmentVariable("ADZERO_KEYSTORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("ADZERO_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("ADZERO_KEY_PASSWORD").get()
            }
        }
    }
    // No dependency list encrypted with Google's key in the APK signing block or the bundle:
    // F-Droid rejects it, and it is not needed outside Google Play.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        sourceCompatibility = AndroidVersions.JAVA
        targetCompatibility = AndroidVersions.JAVA
    }
    buildFeatures {
        buildConfig = true
    }
    lint {
        warningsAsErrors = false
        checkDependencies = true
    }
}

dependencies {
    implementation(project(":core:data"))
    implementation(project(":core:design"))
    implementation(project(":feature:activity"))
    implementation(project(":feature:filters"))
    implementation(project(":feature:firewall"))
    implementation(project(":feature:home"))
    implementation(project(":feature:onboarding"))
    implementation(project(":feature:privacy"))
    implementation(project(":feature:reward"))
    implementation(project(":feature:settings"))
    implementation(project(":vpn"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.androidx.core)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.hilt.lifecycle.viewmodel.compose)
    implementation(libs.navigation.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.runner)
    debugImplementation(libs.compose.ui.test.manifest)
}

// The firewall device tests drive two probe apps with their own UIDs (testing/probe), so install them first.
tasks.matching { it.name == "connectedDebugAndroidTest" }.configureEach {
    dependsOn(":testing:probe:installADebug", ":testing:probe:installBDebug")
}
