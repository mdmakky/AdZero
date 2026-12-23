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
    ":firewall",
    ":feature:activity",
    ":feature:firewall",
    ":feature:filters",
    ":feature:home",
    ":feature:network",
    ":feature:onboarding",
    ":feature:privacy",
    ":feature:reward",
    ":feature:settings",
    ":testing:probe",
    ":vpn",
)
