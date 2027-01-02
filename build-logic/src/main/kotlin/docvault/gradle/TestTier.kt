package docvault.gradle

import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.logging.Logging
import org.gradle.api.provider.Property
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.TestDescriptor
import org.gradle.api.tasks.testing.TestListener
import org.gradle.api.tasks.testing.TestResult
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.register
import org.gradle.work.DisableCachingByDefault

enum class TestTier(val task: String, val rule: String) {
  FAST("testFast", "Tests that start nothing."),
  SERVICES("testServices", "Tests that start the containers they need."),
  KUBERNETES("testKubernetes", "Tests that get a cluster."),
  STACK("testStack", "Tests that get a running stack."),
}

/** Only one test task at a time holds it, so container tests of two modules never overlap. */
abstract class DockerSlot : BuildService<BuildServiceParameters.None>

/** Gradle skips a test task without test classes and reports success. This task fails instead. */
@DisableCachingByDefault(because = "It only looks at a list of files")
abstract class RequireTests : DefaultTask() {
  @get:Input abstract val module: Property<String>

  @get:InputFiles
  @get:IgnoreEmptyDirectories
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val testClasses: ConfigurableFileCollection

  @TaskAction
  fun requireTests() {
    if (testClasses.asFileTree.none { it.name.endsWith(".class") }) {
      throw GradleException("${module.get()} names a test tier but has no test")
    }
  }
}

/** One line for each test class. When a job ends at its time limit, the log shows which one ran. */
internal class NamesTestClasses : TestListener {
  override fun beforeSuite(suite: TestDescriptor) {
    // The suites above a class have no class, and a suite below it belongs to one method.
    if (suite.className != null && suite.parent?.className == null) {
      Logging.getLogger(NamesTestClasses::class.java).lifecycle("${suite.className} starts")
    }
  }

  override fun afterSuite(suite: TestDescriptor, result: TestResult) = Unit

  override fun beforeTest(testDescriptor: TestDescriptor) = Unit

  override fun afterTest(testDescriptor: TestDescriptor, result: TestResult) = Unit
}

/** A module names its tier in one line: `testTier { fast() }`. */
abstract class TestTierExtension @Inject constructor(private val project: Project) {
  internal var tier: TestTier? = null
    private set

  fun fast() = choose(TestTier.FAST)

  fun services() = choose(TestTier.SERVICES)

  fun kubernetes() = choose(TestTier.KUBERNETES)

  fun stack() = choose(TestTier.STACK)

  private fun choose(chosen: TestTier) {
    if (tier != null) throw GradleException("$project names two test tiers: $tier and $chosen")
    tier = chosen
    val testTask = project.registerTierTask(chosen)
    if (chosen == TestTier.FAST) {
      project.tasks.named("check") { dependsOn(testTask) }
    }
  }
}

private fun Project.registerTierTask(tier: TestTier): TaskProvider<Test> {
  val tests = extensions.getByType<SourceSetContainer>().getByName("test")
  val requireTests =
    tasks.register<RequireTests>("requireTests") {
      module.set(project.path)
      testClasses.from(tests.output.classesDirs)
    }
  return tasks.register<Test>(tier.task) {
    group = "verification"
    description = tier.rule
    testClassesDirs = tests.output.classesDirs
    classpath = tests.runtimeClasspath
    dependsOn(requireTests)
    useJUnitPlatform()
    failOnNoDiscoveredTests.set(true)
    testLogging.exceptionFormat = TestExceptionFormat.FULL
    reports.html.outputLocation.set(project.layout.buildDirectory.dir("reports/tests/${tier.task}"))
    reports.junitXml.outputLocation.set(
      project.layout.buildDirectory.dir("test-results/${tier.task}"),
    )

    if (tier == TestTier.FAST) addTestListener(NamesTestClasses())

    // The result depends on containers, a cluster or a stack, and Gradle does not see them.
    if (tier != TestTier.FAST) {
      outputs.upToDateWhen { false }
      outputs.doNotCacheIf("the result depends on things outside the build") { true }
    }
    if (tier == TestTier.SERVICES) {
      // When a job ends at its time limit, the last line names the test that did not end.
      testLogging.events(TestLogEvent.FAILED, TestLogEvent.STARTED)
      usesService(
        project.gradle.sharedServices.registerIfAbsent("dockerSlot", DockerSlot::class.java) {
          maxParallelUsages.set(1)
        },
      )
    }
  }
}
