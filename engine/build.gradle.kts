plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = AndroidVersions.JAVA
    targetCompatibility = AndroidVersions.JAVA
}

kotlin {
    compilerOptions.jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
}

dependencies {
    api(libs.coroutines.core)
    implementation(libs.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.okhttp.tls)
}
