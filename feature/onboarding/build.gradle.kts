plugins {
    id("adzero.compose")
}

android {
    namespace = "app.adzero.feature.onboarding"
}

dependencies {
    implementation(project(":core:design"))
    implementation(libs.activity.compose)
}
