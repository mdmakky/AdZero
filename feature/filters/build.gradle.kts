plugins {
    id("adzero.compose")
}

android {
    namespace = "app.adzero.feature.filters"
}

dependencies {
    implementation(project(":core:data"))
    implementation(project(":core:design"))
}
