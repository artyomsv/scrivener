plugins {
  id("docvault.java-library")
  id("docvault.test-tier")
}

testTier { fast() }

// This module only holds the schemas. Its tests read them with a validator.
dependencies { testImplementation(libs.json.schema.validator) }

tasks.named<Test>("testFast") {
  // The tests compare the lists of this module with the lists of the specification.
  inputs
    .files(
      layout.settingsDirectory.file("docs/spec/README.md"),
      layout.settingsDirectory.file("docs/spec/04-jobs-and-sandbox.md"),
      layout.settingsDirectory.file("docs/spec/05-documents-and-search.md"),
      layout.settingsDirectory.file("docs/spec/06-ai-analyst.md"),
    )
    .withPropertyName("specification")
    .withPathSensitivity(PathSensitivity.RELATIVE)

  // DependenciesTest reads the names of all jars of this module and, as a control, of its tests.
  val mainJars: FileCollection =
    project.configurations.compileClasspath.get() + project.configurations.runtimeClasspath.get()
  val testJars: FileCollection = project.configurations.testRuntimeClasspath.get()
  inputs.files(mainJars).withPropertyName("mainJars").withNormalizer(ClasspathNormalizer::class)
  doFirst {
    val test = this as Test
    test.systemProperty("docvault.mainJars", mainJars.joinToString(",") { it.name })
    test.systemProperty("docvault.testJars", testJars.joinToString(",") { it.name })
  }
}
