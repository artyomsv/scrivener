plugins {
  java
  alias(libs.plugins.quarkus)
}

dependencies {
  implementation(enforcedPlatform("io.quarkus:quarkus-bom:${libs.versions.quarkus.get()}"))
  implementation("io.quarkus:quarkus-rest")
}

tasks.withType<JavaCompile>().configureEach {
  options.release = 25
  options.compilerArgs.add("-parameters")
}
