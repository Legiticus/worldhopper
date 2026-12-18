plugins {
    // Since the velocity project has no source code, no java plugin is required. This project only exists to hold tasks.
    id("xyz.jpenilla.run-velocity") // Version from root build file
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