plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    id("dev.detekt")
    id("com.autonomousapps.dependency-analysis")
    jacoco
}

// main
val kotlinVersion: String = project.property("kotlinVersion") as String
val kotlinSerializationVersion: String = project.property("kotlinSerializationVersion") as String
// test
val junitVersion: String = project.property("junitVersion") as String
val jqwikVersion: String = project.property("jqwikVersion") as String
val jimfsVersion: String = project.property("jimfsVersion") as String
// quality
val jacocoVersion: String = project.property("jacocoVersion") as String
val detektVersion: String = project.property("detektVersion") as String

group = "eu.pieland"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

dependencies {
    detektPlugins("dev.detekt:detekt-rules-libraries:$detektVersion")
    detektPlugins("dev.detekt:detekt-rules-ktlint-wrapper:$detektVersion")

    implementation("org.jetbrains.kotlinx:kotlinx-serialization-core:$kotlinSerializationVersion")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:$kotlinSerializationVersion")

    testImplementation(kotlin("test:$kotlinVersion"))

    testImplementation("org.junit.jupiter:junit-jupiter:$junitVersion")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")

    testImplementation("net.jqwik:jqwik-api:$jqwikVersion")
    testImplementation("net.jqwik:jqwik-kotlin:$jqwikVersion")
    testImplementation("com.google.jimfs:jimfs:$jimfsVersion")
}

detekt {
    debug = false
}

tasks.test {
    minHeapSize = "8g"
    maxHeapSize = "16g"
    useJUnitPlatform {
        includeEngines("junit-jupiter", "jqwik")
        excludeTags("slow")
    }
}

tasks.register<Test>("slowTest") {
    description = "Runs tests tagged slow."
    group = "verification"
    dependsOn(tasks.testClasses)
    minHeapSize = "8g"
    maxHeapSize = "16g"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform {
        includeEngines("junit-jupiter", "jqwik")
        includeTags("slow")
    }
}

tasks.jacocoTestReport {
    dependsOn(tasks.test) // tests are required to run before generating the report
    executionData(tasks.named<Test>("slowTest").get())

    reports {
        xml.required = true
        html.required = false
        csv.required = false
    }
}

jacoco {
    toolVersion = jacocoVersion
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        freeCompilerArgs = listOf(
            "-Xnullability-annotations=@org.jspecify.annotations:strict",
            "-Xemit-jvm-type-annotations",
            "-Xcontext-sensitive-resolution",
            "-Xreturn-value-checker=full",
            "-Xwhen-expressions=indy",
        )
        progressiveMode = true
        javaParameters = false
        allWarningsAsErrors = true
        extraWarnings = true
    }
    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation()
}

dependencyAnalysis {
    usage {
        analysis {
            checkSuperClasses(true) // false by default
        }
    }
}
