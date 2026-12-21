import org.gradle.api.artifacts.VersionCatalogsExtension

plugins {
    id("adzero.library")
    id("org.jetbrains.kotlin.plugin.compose")
}

private val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

dependencies {
    "implementation"(platform(libs.findLibrary("compose-bom").get()))
    "implementation"(libs.findLibrary("compose-ui").get())
    "implementation"(libs.findLibrary("compose-foundation").get())
    "implementation"(libs.findLibrary("compose-material3").get())
}
