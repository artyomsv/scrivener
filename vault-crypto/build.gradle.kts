plugins {
  id("docvault.java-library")
  id("docvault.test-tier")
}

testTier { fast() }

dependencies { api(libs.tink) }

tasks.named<Test>("testFast") {
  // The tests compare the labels with the tables of the specification and read the test vectors.
  inputs
    .files(
      layout.settingsDirectory.file("docs/spec/01-keys-and-sessions.md"),
      layout.projectDirectory.file("src/test/vectors/suite-1.json"),
      layout.projectDirectory.file("src/test/vectors/corpus-signature.json"),
    )
    .withPropertyName("specification")
    .withPathSensitivity(PathSensitivity.RELATIVE)
}
