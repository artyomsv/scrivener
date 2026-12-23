// The lock file of the plugins. The modules have their own lock files (docvault.java-base).
buildscript {
  dependencyLocking {
    lockAllConfigurations()
    lockMode = LockMode.STRICT
  }
}

// Loads the convention plugins once for all modules. Without this line, modules with other plugins
// load them again, and Spotless and the Docker slot of the tests stop being shared.
plugins { id("docvault.java-base") apply false }

// The job java-services calls this name. Gradle runs it in each module that has the tier "services",
// and without this line the call fails as long as no module has it.
tasks.register("testServices") {
  group = "verification"
  description = "Runs the tests of all modules that start containers."
}
