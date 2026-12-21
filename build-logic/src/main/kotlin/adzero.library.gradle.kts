plugins {
    id("com.android.library")
}

android {
    compileSdk {
        version = release(AndroidVersions.COMPILE) {
            minorApiLevel = AndroidVersions.COMPILE_MINOR
        }
    }
    defaultConfig {
        minSdk = AndroidVersions.MIN
    }
    compileOptions {
        sourceCompatibility = AndroidVersions.JAVA
        targetCompatibility = AndroidVersions.JAVA
    }
}
