plugins {
    id("adzero.compose")
}

android {
    namespace = "app.adzero.feature.activity"
}

dependencies {
    implementation(project(":core:data"))
    implementation(project(":core:design"))
}
