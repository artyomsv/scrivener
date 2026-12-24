plugins {
  id("docvault.quarkus-service")
  id("docvault.test-tier")
}

testTier { services() }

dependencies {
  implementation(project(":vault-crypto"))
  implementation(libs.agroal.pool)
  implementation(libs.flyway.database.postgresql)
  implementation(libs.postgresql)
  implementation(libs.quarkus.config.yaml)
  implementation(libs.quarkus.rest.jackson)
  implementation(libs.quarkus.smallrye.health)

  testImplementation(libs.testcontainers)
}

// Testcontainers starts this image itself, so its digest must come from our list too.
val ryuk =
  providers
    .fileContents(layout.settingsDirectory.file("deploy/images.lock"))
    .asText
    .map { text -> text.lines().first { it.startsWith("ryuk ") }.substringAfterLast(' ') }

tasks.withType<Test>().configureEach {
  environment("TESTCONTAINERS_RYUK_CONTAINER_IMAGE", ryuk.get())
}

// One test starts the built service as its own process, as an image does.
tasks.named<Test>("testServices") {
  inputs
    .dir(layout.settingsDirectory.dir("testdata/formats"))
    .withPropertyName("formatSamples")
    .withPathSensitivity(PathSensitivity.RELATIVE)
  dependsOn(tasks.named("quarkusBuild"))
  val jar = layout.buildDirectory.file("quarkus-app/quarkus-run.jar")
  systemProperty("docvault.service.jar", jar.get().asFile.path)
}
