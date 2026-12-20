pluginManagement {
    repositories { google(); mavenCentral()
        maven("https://api.xposed.info/"); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral()
        maven("https://api.xposed.info/") }
}
rootProject.name = "NovaDesk"
include(":app")
