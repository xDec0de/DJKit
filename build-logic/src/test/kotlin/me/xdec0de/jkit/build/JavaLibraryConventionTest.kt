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

    private fun project(source: String, dependencies: String = "", test: String? = null, benchmark: String? = null) {
        dir.resolve("settings.gradle.kts").writeText("""rootProject.name = "demo"""")
        dir.resolve("build.gradle.kts").writeText(
            """
            // PIT only mutates classes under the group.
            plugins { id("jkit.java-library") }
            group = "demo"
            version = "1.2.3"
            description = "A demo library"
            repositories { mavenCentral() }
            dependencies {
                $dependencies
                testImplementation(platform("org.junit:junit-bom:6.1.3"))
                testImplementation("org.junit.jupiter:junit-jupiter")
                testRuntimeOnly("org.junit.platform:junit-platform-launcher")
            }
            """.trimIndent()
        )
        dir.resolve("src/main/java/demo").apply { mkdirs() }.resolve("Demo.java").writeText(source)
        if (test != null)
            dir.resolve("src/test/java/demo").apply { mkdirs() }.resolve("DemoTest.java").writeText(test)
        if (benchmark != null)
            dir.resolve("src/jmh/java/demo").apply { mkdirs() }.resolve("DemoBenchmark.java").writeText(benchmark)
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

        val published = local.resolve("demo/demo/1.2.3")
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

    private val sign = """
        package demo;

        public final class Demo {
            private Demo() {
            }

            public static int sign(int value) {
                if (value < 0)
                    return -1;
                return 1;
            }
        }
        """.trimIndent()

    private fun signTest(body: String) = """
        package demo;

        import static org.junit.jupiter.api.Assertions.assertEquals;

        import org.junit.jupiter.api.Test;

        class DemoTest {
            @Test
            void sign() {
                $body
            }
        }
        """.trimIndent()

    @Test
    fun `fails the coverage check when a branch is never run`() {
        project(sign, test = signTest("assertEquals(1, Demo.sign(5));"))
        val failed = runner("jacocoTestCoverageVerification").buildAndFail()
        assertTrue(failed.output.contains("branches covered ratio"), failed.output)

        project(sign, test = signTest("assertEquals(-1, Demo.sign(-5)); assertEquals(1, Demo.sign(5));"))
        runner("jacocoTestCoverageVerification").build()
    }

    @Test
    fun `fails the mutation check when tests run code without checking it`() {
        // Covers every line but checks nothing.
        project(sign, test = signTest("Demo.sign(-5); Demo.sign(0); Demo.sign(5);"))
        runner("jacocoTestCoverageVerification").build()
        val failed = runner("pitest").buildAndFail()
        assertTrue(failed.output.contains("Mutation score"), failed.output)

        project(sign, test = signTest("assertEquals(-1, Demo.sign(-5)); assertEquals(1, Demo.sign(0)); assertEquals(1, Demo.sign(5));"))
        runner("pitest").build()
    }

    @Test
    fun `runs benchmarks with the allocation profiler and without the jit when asked`() {
        project(
            sign,
            benchmark = """
                package demo;

                import org.openjdk.jmh.annotations.Benchmark;

                public class DemoBenchmark {
                    @Benchmark
                    public int sign() {
                        return Demo.sign(-5);
                    }
                }
                """.trimIndent()
        )
        runner("jmh", "-Pjkit.jmh.quick", "-Pjkit.jmh.mode=interpreted").build()
        val results = dir.resolve("build/reports/jmh/results.json").readText()
        assertTrue(results.contains("gc.alloc.rate.norm"), results)
        assertTrue(results.contains("-Xint"), results)

        val failed = runner("jmh", "-Pjkit.jmh.quick", "-Pjkit.jmh.mode=fast").buildAndFail()
        assertTrue(failed.output.contains("jkit.jmh.mode must be full, interpreted or c1"), failed.output)
    }
}
