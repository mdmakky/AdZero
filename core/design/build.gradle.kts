plugins {
    id("adzero.compose")
}

android {
    namespace = "app.adzero.design"
}

dependencies {
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.junit)
}
