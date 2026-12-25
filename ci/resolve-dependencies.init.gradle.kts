// For ci/dependency-files.sh. Gradle writes hashes and lock entries only for what it resolves, so
// this task resolves everything that a project can ask for.
//
// It also finds each library that asks for a range of versions. The answer for a range is another one when
// a new version comes, and Gradle asks every repository for it.
fun isRange(version: String) = version.any { it in "[]()," } || version.endsWith("+") || version.startsWith("latest.")

allprojects {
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
