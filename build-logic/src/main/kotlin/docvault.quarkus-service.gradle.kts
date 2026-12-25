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

// The web page of the dev mode brings libraries that ask for ranges of versions, so Gradle asks
// every repository for them. Nobody starts the dev mode here. Quarkus reads this configuration in
// each build, so it stays, without the page.
configurations
  .matching { it.name == "quarkusDevRuntimeClasspathConfigurationDeployment" }
  .configureEach {
    exclude(group = "io.quarkus", module = "quarkus-devui-deployment")
    exclude(group = "io.quarkus", module = "quarkus-devui-resources")
  }

// The classes of Vert.x name annotations of a library that only its own build has.
tasks.withType<JavaCompile>().configureEach { options.compilerArgs.add("-Xlint:-classfile") }

// A test never starts a Keycloak that is not ours, and no variable of a computer changes the
// profile.
tasks.withType<Test>().configureEach {
  systemProperty("quarkus.test.profile", "test")
  systemProperty("quarkus.keycloak.devservices.enabled", "false")
}
