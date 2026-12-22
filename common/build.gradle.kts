plugins {
    id("java-library")
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.4.1.build.+")
    compileOnly("com.zaxxer:HikariCP:7.1.0")
    compileOnly("org.postgresql:postgresql:42.7.15")
}
dependencies {
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")

    // compileOnly dependencies are not on the test classpath: add the ones the tests need
    testImplementation("com.zaxxer:HikariCP:7.1.0")
    testImplementation("org.postgresql:postgresql:42.7.15")
    testRuntimeOnly("org.slf4j:slf4j-simple:2.0.17")
}

tasks.test {
    useJUnitPlatform()

    // DatabaseTest needs a disposable PostgreSQL database, e.g.
    //   docker run -d --name wh_test_db -e POSTGRES_PASSWORD=test -p 55432:5432 postgres:19
    //   WH_TEST_JDBC_URL=jdbc:postgresql://localhost:55432/postgres ./gradlew :common:test
    // (WH_TEST_DB_USER / WH_TEST_DB_PASSWORD default to postgres / test)
    // Without the variable those tests are skipped (e.g. in CI). NEVER point it at the real worldhopper database:
    // the tests drop and recreate the tables.
    val jdbcUrl = providers.environmentVariable("WH_TEST_JDBC_URL").orElse("")
    inputs.property("whTestJdbcUrl", jdbcUrl) // re-run when the variable changes
    outputs.upToDateWhen { jdbcUrl.get().isEmpty() } // with a database, always re-run (state lives outside Gradle)
    outputs.cacheIf { jdbcUrl.get().isEmpty() }       // ...and never reuse a cached result
    testLogging { events("passed", "skipped", "failed") }
}
