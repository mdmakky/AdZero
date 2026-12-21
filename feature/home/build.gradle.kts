plugins {
    id("adzero.compose")
}

android {
    namespace = "app.adzero.feature.home"
}

dependencies {
    implementation(project(":core:design"))
    implementation(project(":vpn"))
}
