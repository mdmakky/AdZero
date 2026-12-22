plugins {
    id("adzero.compose")
}

android {
    namespace = "app.adzero.feature.privacy"
}

dependencies {
    implementation(project(":core:data"))
    implementation(project(":core:design"))
}
