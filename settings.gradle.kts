pluginManagement {
    val quarkusPluginId: String by settings
    val quarkusPluginVersion: String by settings

    repositories {
        gradlePluginPortal()
        mavenCentral()
    }

    plugins {
        id(quarkusPluginId) version quarkusPluginVersion
    }
}

rootProject.name = "janus-backend"
