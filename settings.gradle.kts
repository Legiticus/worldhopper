plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
rootProject.name = "WorldHopper"

// Include projects
include("common", "homeworld", "otherworld", "proxy")

// Repositories for all projects declared once
dependencyResolutionManagement {
    repositories {
        mavenCentral()
        maven("https://repo.papermc.io/repository/maven-public/")
    }
}