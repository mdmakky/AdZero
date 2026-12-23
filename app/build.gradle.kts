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
        // M8 versioning (docs/m8/release.md): versionName is the only source; versionCode =
        // major*10000 + minor*1000 + patch, so 0.5.0 stays 5000 and every release sorts above the last.
        // Minor 0-9, patch 0-999. D18: 0.x until the owner calls 1.0.
        versionName = "0.8.0"
        versionCode = versionName!!.split('.').map(String::toInt).let { (major, minor, patch) ->
            require(minor in 0..9 && patch in 0..999) { "versionName $versionName is outside the versionCode scheme" }
            major * 10000 + minor * 1000 + patch
        }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // ponytail: no app-wide abiFilters (owner decision pending, docs/m5/README.md). libadzfwd (:firewall) is
        // built for arm64-v8a and x86_64 only, so a 32-bit phone runs the DNS-only tunnel (M1-M4 behaviour) but
        // cannot load the firewall engine. Filtering to 64-bit here would stop 32-bit phones installing at all.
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
    implementation(project(":feature:network"))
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
