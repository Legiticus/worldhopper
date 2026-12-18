plugins {
    id("com.gradleup.shadow") version "9.2.2" apply false
    id("xyz.jpenilla.run-paper") version "3.1.0" apply false
    id("xyz.jpenilla.run-velocity") version "3.1.0" apply false
}

// Register task to start Postgres docker container
tasks.register<Exec>("dbUp") {
    group = "worldhopper" // groups the task into './gradlew tasks'
    description = "Starts the PostgreSQL container and waits until it is running."
    commandLine("docker", "compose", "up", "-d", "--wait")
}

tasks.register<Exec>("dbDown") {
    group = "worldhopper"
    description = "Stops the PostgreSQL container and waits until it is finished running."
    commandLine("docker", "compose", "down")
}

tasks.register("run") {
    group = "worldhopper"
    description = "Builds both plugins, starts the velocity proxy, and runs both paper servers"
    dependsOn(":proxy:runVelocity", ":homeworld:runServer", ":otherworld:runServer")
}
