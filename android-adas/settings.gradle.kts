pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "EVCarHUD-ADAS"
include(":app")
include(":layoutlab") // #43 Layout Lab V1: app riêng, chỉ bố cục giả lập
