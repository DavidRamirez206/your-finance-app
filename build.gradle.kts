plugins {
    kotlin("jvm") version "2.3.21" apply false
    kotlin("plugin.spring") version "2.3.21" apply false
    id("org.springframework.boot") version "3.5.6" apply false
    id("io.spring.dependency-management") version "1.1.7" apply false
}

// ADR-0031: one code coverage report for the rules and the backend, in build/reports/jacoco/index.html.
plugins.apply("jacoco")
extensions.configure<JacocoPluginExtension> { toolVersion = "0.8.14" }

tasks.register<JacocoReport>("coverage") {
    group = "verification"
    description = "Runs the tests of rules and backend and writes one code coverage report."
    val modules = listOf(project(":rules"), project(":backend"))
    modules.forEach { dependsOn("${it.path}:test") }
    classDirectories.setFrom(modules.map { it.layout.buildDirectory.dir("classes/kotlin/main") })
    sourceDirectories.setFrom(modules.map { it.file("src/main/kotlin") })
    executionData.setFrom(modules.map { it.layout.buildDirectory.file("jacoco/test.exec") })
    reports {
        html.required.set(true)
        html.outputLocation.set(layout.buildDirectory.dir("reports/jacoco"))
        xml.required.set(true)
        xml.outputLocation.set(layout.buildDirectory.file("reports/jacoco/jacoco.xml"))
    }
    // The HTML tables show covered lines as a percentage too, next to the counts.
    val linesScript = file("gradle/jacoco-lines.js")
    inputs.file(linesScript)
    doLast {
        val js = linesScript.readText()
        fileTree(reports.html.outputLocation.get().asFile) { include("**/*.html") }.forEach { f ->
            f.writeText(f.readText().replace("</body>", "<script>$js</script></body>"))
        }
    }
}
