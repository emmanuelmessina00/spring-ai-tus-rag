 import org.gradle.testing.jacoco.plugins.JacocoPlugin
import org.gradle.testing.jacoco.tasks.JacocoReport
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.*
import org.gradle.api.tasks.SourceSetContainer

plugins {
    jacoco
    kotlin("jvm") version "2.2.0" apply false
    kotlin("plugin.spring") version "2.2.0" apply false
    kotlin("plugin.jpa") version "2.2.0" apply false
    id("org.springframework.boot") version "3.5.7" apply false
    id("io.spring.dependency-management") version "1.1.7" apply false
    id("org.flywaydb.flyway") version "11.15.0" apply false
}

jacoco {
    toolVersion = "0.8.12"
}

allprojects {
    repositories {
        mavenCentral()
    }
}

subprojects {
    // Apply JaCoCo to all subprojects so their unit/integration tests produce execution data
    apply(plugin = "jacoco")

    // Ensure JUnit Platform and generate per-module reports (useful for debugging)
    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        finalizedBy(tasks.named("jacocoTestReport"))
    }

    tasks.withType<JacocoReport>().configureEach {
        dependsOn(tasks.named("test"))
        reports {
            xml.required.set(true)
            html.required.set(true)
            csv.required.set(false)
        }
    }
}

// Aggregate coverage across all modules into a single report
val jacocoRootReport by tasks.registering(JacocoReport::class) {
    group = "verification"
    description = "Generates an aggregate JaCoCo coverage report for all subprojects."

    // Make sure all tests ran so execution data exists
    dependsOn(subprojects.map { it.tasks.matching { t -> t.name == "test" } })

    // Collect execution data from all subprojects
    val execFiles = files(subprojects.map { sp ->
        sp.layout.buildDirectory.file("jacoco/test.exec").get().asFile
    }).filter { it.exists() }

    executionData.setFrom(execFiles)

    // Collect classes and sources from all subprojects (main source sets)
    val classDirs = files(subprojects.mapNotNull { sp ->
        sp.extensions.findByType(SourceSetContainer::class)?.named("main")?.get()?.output
    })
    val srcDirs = files(subprojects.flatMap { sp ->
        sp.extensions.findByType(SourceSetContainer::class)?.named("main")?.get()?.allSource?.srcDirs ?: emptySet()
    })

    classDirectories.setFrom(classDirs)
    sourceDirectories.setFrom(srcDirs)

    reports {
        xml.required.set(true)
        xml.outputLocation.set(layout.buildDirectory.file("reports/jacoco/jacocoRootReport/jacocoRootReport.xml"))
        html.required.set(true)
        html.outputLocation.set(layout.buildDirectory.dir("reports/jacoco/jacocoRootReport/html"))
        csv.required.set(false)
    }
}

// Make the standard verification lifecycle depend on the aggregate report
tasks.register("coverage") {
    group = "verification"
    description = "Runs tests in all modules and generates a single aggregated coverage report."
    //dependsOn(":test")
    dependsOn(jacocoRootReport)
}


/*
// Disable all tests temporarily per current development needs
subprojects {
    tasks.withType<Test>().configureEach {
        enabled = false
    }
    tasks.withType<JacocoReport>().configureEach {
        enabled = false
    }
    // Also disable compilation of test sources to avoid build failures due to outdated tests
    tasks.matching { it.name == "compileTestKotlin" || it.name == "compileTestJava" || it.name == "testClasses" }.configureEach {
        enabled = false
    }
}


// Additional global disable to prevent compiling outdated test sources during development
subprojects {
    tasks.matching { it.name == "compileTestKotlin" || it.name == "compileTestJava" || it.name == "testClasses" }.configureEach {
        enabled = false
    }
}
 */
