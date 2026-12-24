// For ci/dependency-files.sh. Gradle writes hashes and lock entries only for what it resolves, so
// this task resolves everything that a project can ask for.
allprojects {
  tasks.register("resolveDependencies") {
    notCompatibleWithConfigurationCache("It reads the configurations of its project")
    doLast { project.configurations.filter { it.isCanBeResolved }.forEach { it.resolve() } }
  }
}
