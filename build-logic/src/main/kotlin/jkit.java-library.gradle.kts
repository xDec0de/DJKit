plugins {
    `java-library`
    `maven-publish`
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
