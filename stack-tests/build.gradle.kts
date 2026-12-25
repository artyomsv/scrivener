// Black-box tests of a running local stack. They know only its addresses and the files of its folder.
// ci/test-stack.sh starts a stack and gives its folder with -PstackFolder.
plugins {
  id("docvault.java-base")
  id("docvault.test-tier")
}

testTier { stack() }

val stackFolder =
  layout.settingsDirectory.dir(providers.gradleProperty("stackFolder").orElse("deploy/local"))

tasks.named<Test>("testStack") {
  systemProperty("docvault.stack.folder", stackFolder.get().asFile.path)
  // Java asks the system for each name, and not each system knows the names under "localhost".
  systemProperty("jdk.net.hosts.file", file("hosts").path)
}
