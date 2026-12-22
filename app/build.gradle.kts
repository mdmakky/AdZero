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
        versionCode = 2
        versionName = "0.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        release {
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
