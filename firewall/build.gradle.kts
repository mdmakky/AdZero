// M2 per-app firewall engine: the native forwarder (lwIP) and its Kotlin glue.
plugins {
    id("adzero.library")
}

android {
    namespace = "app.adzero.firewall"
}

dependencies {
    implementation(project(":engine"))

    testImplementation(libs.junit)
}
