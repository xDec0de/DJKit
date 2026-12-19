package me.xdec0de.jkit.build

import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.DataInputStream
import java.io.File

class JavaLibraryConventionTest {

    @TempDir
    lateinit var dir: File

    private fun project(source: String, dependencies: String = "") {
        dir.resolve("settings.gradle.kts").writeText("""rootProject.name = "demo"""")
        dir.resolve("build.gradle.kts").writeText(
            """
            plugins { id("jkit.java-library") }
            group = "test.jkit"
            version = "1.2.3"
            description = "A demo library"
            repositories { mavenCentral() }
            dependencies { $dependencies }
            """.trimIndent()
        )
        dir.resolve("src/main/java/demo").apply { mkdirs() }.resolve("Demo.java").writeText(source)
    }

    private fun runner(vararg arguments: String): GradleRunner =
        GradleRunner.create().withProjectDir(dir).withPluginClasspath().withArguments(*arguments, "--stacktrace")

    @Test
    fun `publishes a pom that carries the module's dependencies and its sources and javadoc`() {
        project(
            "package demo;\n\n/** A demo. */\npublic final class Demo {\n    private Demo() {\n    }\n}\n",
            """api("org.jetbrains:annotations:26.0.2"); implementation("com.google.code.findbugs:jsr305:3.0.2")"""
        )
        val local = dir.resolve("m2")
        runner("publishToMavenLocal", "-Dmaven.repo.local=${local.path}").build()

        val published = local.resolve("test/jkit/demo/1.2.3")
        val pom = published.resolve("demo-1.2.3.pom").readText()
        assertTrue(Regex("<artifactId>annotations</artifactId>\\s*<version>26.0.2</version>\\s*<scope>compile</scope>").containsMatchIn(pom), pom)
        assertTrue(Regex("<artifactId>jsr305</artifactId>\\s*<version>3.0.2</version>\\s*<scope>runtime</scope>").containsMatchIn(pom), pom)
        assertTrue(pom.contains("<description>A demo library</description>"), pom)
        assertTrue(pom.contains("<name>MIT License</name>"), pom)
        for (file in listOf("demo-1.2.3.jar", "demo-1.2.3-sources.jar", "demo-1.2.3-javadoc.jar", "demo-1.2.3.module"))
            assertTrue(published.resolve(file).isFile, "missing $file")
    }

    @Test
    fun `compiles for the java floor and refuses newer APIs`() {
        project("package demo;\n\npublic final class Demo {\n}\n")
        runner("compileJava").build()
        val major = DataInputStream(dir.resolve("build/classes/java/main/demo/Demo.class").inputStream()).use {
            it.skipBytes(6)
            it.readUnsignedShort()
        }
        assertEquals(65, major, "Java 21 class files are major version 65")

        // Gatherers are Java 24.
        project("package demo;\n\npublic final class Demo {\n    Object g = java.util.stream.Gatherers.windowFixed(2);\n}\n")
        val failed = runner("compileJava").buildAndFail()
        assertTrue(failed.output.contains("Gatherers"), failed.output)
    }
}
