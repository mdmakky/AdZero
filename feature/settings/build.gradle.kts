plugins {
    id("adzero.compose")
}

android {
    namespace = "app.adzero.feature.settings"
}

dependencies {
    implementation(project(":core:data"))
    implementation(project(":core:design"))
}
