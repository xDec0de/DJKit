import me.xdec0de.jkit.build.ToolVersions

plugins {
    `java-library`
    `maven-publish`
    jacoco
    id("info.solidsoft.pitest")
    id("me.champeau.jmh")
}

val javaRelease = providers.gradleProperty("jkit.javaRelease").map(String::toInt).orElse(21)

java {
    // Test on the minimum Java we support.
    toolchain.languageVersion = javaRelease.map(JavaLanguageVersion::of)
    withSourcesJar()
    withJavadocJar()
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = javaRelease
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing", "-Werror"))
}

tasks.withType<Javadoc>().configureEach {
    options.encoding = "UTF-8"
    (options as StandardJavadocDocletOptions).addBooleanOption("Xdoclint:all,-missing", true)
}

// The test projects in build-logic have no catalog.
extensions.findByType<VersionCatalogsExtension>()?.find("libs")?.orElse(null)?.let { catalog ->
    dependencies {
        "testImplementation"(platform(catalog.findLibrary("junit-bom").get()))
        "testImplementation"(catalog.findLibrary("junit-jupiter").get())
        "testRuntimeOnly"(catalog.findLibrary("junit-launcher").get())
    }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

/*
 - Coverage
 */

val coverageMinimum = providers.gradleProperty("jkit.coverage.minimum").map(String::toBigDecimal).orElse("0.95".toBigDecimal())

jacoco {
    toolVersion = ToolVersions.JACOCO
}

tasks.jacocoTestReport {
    dependsOn(tasks.test)
    reports {
        xml.required = true
        html.required = true
    }
}

tasks.jacocoTestCoverageVerification {
    dependsOn(tasks.test)
    violationRules {
        rule {
            limit {
                counter = "BRANCH"
                minimum = coverageMinimum.get()
            }
            limit {
                counter = "LINE"
                minimum = coverageMinimum.get()
            }
        }
    }
}

/*
 - Mutation testing
 */

pitest {
    pitestVersion = ToolVersions.PITEST
    junit5PluginVersion = ToolVersions.PITEST_JUNIT5
    targetClasses = provider { listOf("${project.group}.*") }
    mutators = listOf("STRONGER")
    threads = (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)
    mutationThreshold = providers.gradleProperty("jkit.mutation.minimum").map(String::toInt).orElse(90)
    outputFormats = listOf("HTML", "XML")
    timestampedReports = false
    failWhenNoMutations = false
}

tasks.check {
    dependsOn(tasks.jacocoTestReport, tasks.jacocoTestCoverageVerification, tasks.named("pitest"))
}

/*
 - Benchmarks
 */

val jmhMode = providers.gradleProperty("jkit.jmh.mode").orElse("full")
val jmhQuick = providers.gradleProperty("jkit.jmh.quick").isPresent

jmh {
    jmhVersion = ToolVersions.JMH
    profilers = listOf("gc")
    resultFormat = "JSON"
    resultsFile = layout.buildDirectory.file("reports/jmh/results.json")
    jvmArgsAppend = jmhMode.map {
        when (it) {
            "full" -> emptyList()
            "interpreted" -> listOf("-Xint")
            "c1" -> listOf("-XX:TieredStopAtLevel=1")
            else -> throw GradleException("jkit.jmh.mode must be full, interpreted or c1, not $it")
        }
    }
    fork = if (jmhQuick) 1 else 3
    warmupIterations = if (jmhQuick) 1 else 5
    iterations = if (jmhQuick) 1 else 5
    warmup = if (jmhQuick) "100ms" else "1s"
    timeOnIteration = if (jmhQuick) "100ms" else "1s"
}

val scmUrl = providers.gradleProperty("jkit.scmUrl").orElse("https://github.com/xDec0de/DJKit")

publishing {
    publications.create<MavenPublication>("maven") {
        from(components["java"])
        pom {
            name = project.name
            description = provider { project.description }
            url = scmUrl
            licenses {
                license {
                    name = "MIT License"
                    url = "https://opensource.org/licenses/MIT"
                }
            }
            developers {
                developer {
                    id = "xDec0de_"
                    name = "xDec0de_"
                }
            }
            scm {
                url = scmUrl
            }
        }
    }
    // No remote repository yet.
}
