pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "AdZero"
include(
    ":app",
    ":core:data",
    ":core:design",
    ":engine",
    ":feature:activity",
    ":feature:filters",
    ":feature:home",
    ":feature:onboarding",
    ":feature:settings",
    ":vpn",
)
