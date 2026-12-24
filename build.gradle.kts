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
