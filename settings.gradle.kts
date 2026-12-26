// Where Gradle downloads the Android/Kotlin build plugins and libraries from.
pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "any_wallpaper"
include(":app")
