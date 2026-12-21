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