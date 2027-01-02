// Black-box tests of a running local stack. They know only its addresses and the files of its folder.
// ci/test-stack.sh starts a stack and gives its folder with -PstackFolder.
// The search for markers also reads the containers. It needs the project name of Compose with
// -PsearchedStack, runs alone and stops the stack (ci/search-stack.sh). The proof of an export does the
// same with -PexportStack (ci/export-proof.sh).
plugins {
  id("docvault.java-base")
  id("docvault.test-tier")
}

testTier { stack() }

// The test of a stolen copy tries keys on the locked records (part 10, section 7).
dependencies { testImplementation(project(":vault-crypto")) }

val stackFolder =
  layout.settingsDirectory.dir(providers.gradleProperty("stackFolder").orElse("deploy/local"))

val searchedStack: String? = providers.gradleProperty("searchedStack").orNull

val exportStack: String? = providers.gradleProperty("exportStack").orNull

tasks.named<Test>("testStack") {
  useJUnitPlatform {
    when {
      searchedStack != null -> includeTags("search")
      exportStack != null -> includeTags("export")
      else -> excludeTags("search", "export")
    }
  }
  (searchedStack ?: exportStack)?.let { systemProperty("docvault.stack.project", it) }
  // BackupCopyTest needs the running stack, and StackSearchTest stops it.
  systemProperty(
    "junit.jupiter.testclass.order.default",
    "org.junit.jupiter.api.ClassOrderer\$OrderAnnotation",
  )
  systemProperty("docvault.stack.folder", stackFolder.get().asFile.path)
  // The known columns of the database, for the test of a stolen copy.
  systemProperty(
    "docvault.columns",
    layout.settingsDirectory.file("vault-service/src/test/resources/columns.csv").asFile.path,
  )
  // Java asks the system for each name, and not each system knows the names under "localhost".
  systemProperty("jdk.net.hosts.file", file("hosts").path)
}
