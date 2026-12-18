plugins {
    java
    id("com.gradleup.shadow") // Version from root build file
    id("xyz.jpenilla.run-paper")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.4.1.build.+")
    implementation(project(":common")) // Build :common first and pack it into the shadow jar
}

tasks {

    processResources {
        val props = mapOf("version" to version)
        inputs.properties(props) // If the versions changes, re-run this task

        // Set placeholder for $version in plugin.yml to the version in gradle.properties
        filesMatching("plugin.yml") {
            expand(props)
        }
    }

    runServer {
        minecraftVersion("26.4.1")
        jvmArgs("-Xms2G", "-Xmx2G")
        args("--host", "127.0.0.1", "--port", "25567", "--online-mode", "false")

        dependsOn(":dbUp") // Depends on Postgres server
    }

}