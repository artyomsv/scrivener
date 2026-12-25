// For ci/dependency-files.sh. Gradle writes hashes and lock entries only for what it resolves, so
// this task resolves everything that a project can ask for.
//
// Not the extension part of the dev mode of Quarkus: nobody starts it here, and its libraries for a web page
// ask for ranges of versions. The answer for a range is another one when a new version comes, and Gradle
// asks every repository for it. Without lock entries the dev mode does not start.
val devMode = "quarkusDevRuntimeClasspathConfigurationDeployment"

fun isRange(version: String) = version.any { it in "[]()," } || version.endsWith("+") || version.startsWith("latest.")

allprojects {
  // With "--write-verification-metadata" Gradle resolves each configuration by itself, also one that the
  // task below leaves out.
  afterEvaluate { configurations.findByName(devMode)?.isCanBeResolved = false }
  tasks.register("resolveDependencies") {
    notCompatibleWithConfigurationCache("It reads the configurations of its project")
    doLast {
      val ranges = sortedSetOf<String>()
      project.configurations
        .filter { it.isCanBeResolved }
        .forEach { configuration ->
          configuration.resolve()
          configuration.incoming.resolutionResult.allDependencies {
            val asked = requested
            if (asked is ModuleComponentSelector && isRange(asked.version)) {
              ranges.add("${configuration.name}: $asked")
            }
          }
        }
      if (ranges.isNotEmpty()) {
        throw GradleException("A version is a range:\n" + ranges.joinToString("\n"))
      }
    }
  }
}
