pluginManagement {
    plugins {
        val kotlinVersion = providers.gradleProperty("kotlinVersion").get()
        val detektVersion = providers.gradleProperty("detektVersion").get()
        val daVersion = providers.gradleProperty("daVersion").get()
        kotlin("jvm") version kotlinVersion
        kotlin("plugin.serialization") version kotlinVersion
        id("dev.detekt") version detektVersion
        id("com.autonomousapps.dependency-analysis") version daVersion
    }
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}

rootProject.name = "PieDelta"
