plugins {
  id("docvault.java-base")
  id("io.quarkus")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

// The build of the images gives the version (part 09, section 2). Nothing reads it from Git.
version = providers.gradleProperty("docvaultVersion").getOrElse("0.0.0-local")

dependencies {
  implementation(enforcedPlatform(libs.findLibrary("quarkus-bom").get()))
  testImplementation(libs.findLibrary("quarkus-junit").get())
}

// A test never starts a Keycloak that is not ours, and no variable of a computer changes the
// profile.
tasks.withType<Test>().configureEach {
  systemProperty("quarkus.profile", "test")
  systemProperty("quarkus.keycloak.devservices.enabled", "false")
}
