// Traffic generator for the firewall device tests. Flavors a and b install as two apps, so they get two UIDs.
plugins {
    id("com.android.application")
}

android {
    namespace = "app.adzero.probe"
    compileSdk {
        version = release(AndroidVersions.COMPILE) {
            minorApiLevel = AndroidVersions.COMPILE_MINOR
        }
    }
    defaultConfig {
        applicationId = "app.adzero.probe"
        minSdk = AndroidVersions.MIN
        targetSdk = AndroidVersions.TARGET
        versionCode = 1
        versionName = "test"
    }
    flavorDimensions += "id"
    productFlavors {
        create("a") { dimension = "id"; applicationIdSuffix = ".a" }
        create("b") { dimension = "id"; applicationIdSuffix = ".b" }
    }
    compileOptions {
        sourceCompatibility = AndroidVersions.JAVA
        targetCompatibility = AndroidVersions.JAVA
    }
}
