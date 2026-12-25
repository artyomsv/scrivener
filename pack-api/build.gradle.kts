plugins {
  id("docvault.java-library")
  id("docvault.test-tier")
  `java-test-fixtures`
}

testTier { fast() }

dependencies {
  // The contract test for all packs gives back tests of JUnit.
  testFixturesApi(platform(libs.junit.bom))
  testFixturesApi(libs.junit.jupiter)
}

tasks.named<Test>("testFast") {
  // The tests compare the types of this module with the specification, and look for extra types.
  inputs
    .files(layout.settingsDirectory.file("docs/spec/README.md"), fileTree("src/main/java"))
    .withPropertyName("specificationAndTypes")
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
