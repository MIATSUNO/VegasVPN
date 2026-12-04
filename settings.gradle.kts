pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://central.sonatype.com/repository/maven-snapshots") {
            content { includeGroup("org.torproject.snapshots") }
        }
    }
}
rootProject.name = "LasVegas"
include(":app")

include(":openvpn-engine")
