// Only the tests of the database exist yet. E04-07 adds the service.
plugins {
  id("docvault.java-base")
  id("docvault.test-tier")
}

testTier { services() }

dependencies {
  testImplementation(libs.testcontainers)
  testRuntimeOnly(libs.postgresql)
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
