plugins {
    id("adzero.compose")
}

android {
    namespace = "app.adzero.feature.reward"
    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
}

dependencies {
    implementation(project(":core:data"))
    implementation(project(":core:design"))

    testImplementation(libs.junit)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.runner)
    debugImplementation(libs.compose.ui.test.manifest)
}

// CopyRulesTest reads the string resources from disk.
tasks.withType<Test>().configureEach { inputs.dir("src/main/res") }
