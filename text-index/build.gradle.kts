plugins {
  id("docvault.java-library")
  id("docvault.test-tier")
}

testTier { fast() }

dependencies {
  api(libs.lucene.core)
  implementation(libs.lucene.analysis.common)
}

// DependenciesTest reads the names of all jars that a user of this module gets.
tasks.named<Test>("testFast") {
  val runtimeJars: FileCollection = project.configurations.runtimeClasspath.get()
  inputs
    .files(runtimeJars)
    .withPropertyName("runtimeJars")
    .withNormalizer(ClasspathNormalizer::class)
  doFirst {
    (this as Test).systemProperty("docvault.runtimeJars", runtimeJars.joinToString(",") { it.name })
  }
}
