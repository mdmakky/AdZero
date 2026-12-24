plugins {
    id("adzero.library")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}

android {
    namespace = "app.adzero.vpn"
    testOptions.unitTests.isReturnDefaultValues = true // android.util.Log
}

dependencies {
    api(project(":engine"))
    api(project(":firewall"))
    implementation(project(":core:data"))
    implementation(libs.androidx.core)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
