plugins {
    java
    id("com.gradleup.shadow")       // Version from root build file
    id("xyz.jpenilla.run-velocity") // Version from root build file
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

dependencies {
    compileOnly("com.velocitypowered:velocity-api:4.4.1")

    // Runs the @Plugin annotations processor during compileJava which writes the velocity-plugin.json
    annotationProcessor("com.velocitypowered:velocity-api:4.4.1")

    // Database loaded into the plugin via shadow jar as velocity has no libraries loader
    implementation("com.zaxxer:HikariCP:7.1.0")
    implementation("org.postgresql:postgresql:42.7.15")
    implementation(project(":common"))

}

// Copies files from version-controlled velocity.toml to Velocity run folder.
val copyVelocityConfig = tasks.register<Copy>("copyVelocityConfig") {
    description = "Copies version-controlled velocity.toml into the proxy's run folder."
    from("velocity.toml")
    into(layout.projectDirectory.dir("run")) // Copy into the run directory of this project.
}

/**
 * Note that for this to work effectively, you will need to manually enable velocity in the paper server 'config/paper-global.yml' files
 * along with pasting the secret contents of proxy/run/forwarding.secret into the 'secret' section
 */
tasks.runVelocity {
    velocityVersion("4.4.1")
    dependsOn(copyVelocityConfig)
}

// Testing dependencies
dependencies {
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("com.velocitypowered:velocity-api:4.4.1") // compileOnly is not on the test classpath
}

tasks.test {
    useJUnitPlatform()
    testLogging { events("passed", "skipped", "failed") }
}
