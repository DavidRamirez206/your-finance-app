// Backend service (ADR-0007, ADR-0009): Spring Boot on Java 21, schema only from src/main/resources/db/data.sql.
plugins {
    jacoco
    kotlin("jvm")
    kotlin("plugin.spring")
    id("org.springframework.boot")
    id("io.spring.dependency-management")
}

group = "com.yourfinanceapp"
version = "0.1.0"

kotlin {
    jvmToolchain(21)
    compilerOptions {
        freeCompilerArgs.addAll("-Xjsr305=strict", "-Xannotation-default-target=param-property")
    }
}

// Docker 29 needs a recent Testcontainers.
extra["testcontainers.version"] = "1.21.4"

dependencies {
    implementation(project(":rules"))
    implementation("org.springframework.boot:spring-boot-starter-web")
    // ADR-0039: the live socket of change notices.
    implementation("org.springframework.boot:spring-boot-starter-websocket")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("com.google.firebase:firebase-admin:9.4.3")
    implementation("org.postgresql:postgresql")

    testImplementation(testFixtures(project(":rules")))
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation(kotlin("test"))
    testImplementation("org.testcontainers:postgresql")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// Local runs take their configuration from the .env file of the repository root (see .env.example).
tasks.named<org.springframework.boot.gradle.tasks.run.BootRun>("bootRun") {
    val envFile = rootProject.file(".env")
    if (envFile.exists()) {
        envFile.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") && it.contains("=") }.forEach { line ->
            val value = line.substringAfter("=").trim()
            if (value.isNotEmpty()) environment(line.substringBefore("=").trim(), value)
        }
    }
}

tasks.test {
    useJUnitPlatform()
    // Integration tests apply the real schema script to a PostgreSQL container.
    systemProperty("yfa.dataSql", file("src/main/resources/db/data.sql").absolutePath)
    systemProperty("yfa.resetSql", rootProject.file("scripts/reset-data.sql").absolutePath)
    // A change to the script runs the tests again.
    inputs.file(file("src/main/resources/db/data.sql")).withPathSensitivity(PathSensitivity.RELATIVE)
    testLogging {
        events("passed", "failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

// ADR-0031: code coverage of the tests; this module's report is in build/reports/jacoco/test/html/index.html.
jacoco {
    toolVersion = "0.8.14"
}

tasks.named<JacocoReport>("jacocoTestReport") {
    dependsOn(tasks.test)
    reports {
        html.required.set(true)
        xml.required.set(true)
    }
}
