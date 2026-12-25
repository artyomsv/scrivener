plugins {
  id("docvault.java-library")
  id("docvault.test-tier")
}

testTier { fast() }

dependencies {
  api(project(":pack-api"))

  testImplementation(testFixtures(project(":pack-api")))
}

tasks.named<Test>("testFast") {
  // The tests compare the pack with the specification and with the texts of the UI.
  inputs
    .files(
      layout.settingsDirectory.file("docs/spec/06-ai-analyst.md"),
      layout.settingsDirectory.file("docs/spec/07-tax-pack-zurich.md"),
      layout.settingsDirectory.dir("ui/src/packs/ch-zh-tax"),
      fileTree("src/main"),
    )
    .withPropertyName("specificationAndTexts")
    .withPathSensitivity(PathSensitivity.RELATIVE)
}
