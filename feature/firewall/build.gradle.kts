plugins {
    id("adzero.compose")
}

android {
    namespace = "app.adzero.feature.firewall"
}

dependencies {
    implementation(project(":core:design"))
}
