rootProject.name = "your-finance-app"

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

// All code lives under src/; the project names stay :rules and :backend.
include(":rules", ":backend")
project(":rules").projectDir = file("src/rules")
project(":backend").projectDir = file("src/backend")
