import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Shared business rules (ADR-0007, ADR-0016): pure Kotlin, used by the backend and the Android app.
plugins {
    jacoco
    kotlin("jvm")
    `java-library`
    `java-test-fixtures`
    `maven-publish`
}

group = "com.yourfinanceapp"
version = "0.11.0"

java {
    // Java 17 bytecode so the Android app can use the library.
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
    withSourcesJar()
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Only the Kotlin standard library at runtime; nothing else (ADR-0016).
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "failed")
    }
}

publishing {
    publications {
        create<MavenPublication>("rules") {
            artifactId = "rules"
            from(components["java"])
        }
    }
    repositories {
        // GitHub Packages of the backend repository; set GITHUB_REPOSITORY, GITHUB_ACTOR and GITHUB_TOKEN.
        maven {
            name = "GitHubPackages"
            url = uri("https://maven.pkg.github.com/${System.getenv("GITHUB_REPOSITORY") ?: "OWNER/your-finance-app"}")
            credentials {
                username = System.getenv("GITHUB_ACTOR")
                password = System.getenv("GITHUB_TOKEN")
            }
        }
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
