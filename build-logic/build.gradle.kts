plugins { `kotlin-dsl` }

fun marker(plugin: Provider<PluginDependency>): Provider<String> =
  plugin.map { "${it.pluginId}:${it.pluginId}.gradle.plugin:${it.version}" }

dependencies {
  implementation(marker(libs.plugins.spotless))
  implementation(marker(libs.plugins.errorprone))

  testImplementation(platform(libs.junit.bom))
  testImplementation(libs.junit.jupiter)
  testRuntimeOnly(libs.junit.launcher)
}

tasks.test {
  useJUnitPlatform()
  val catalogue = file("../gradle/libs.versions.toml")
  inputs.file(catalogue).withPathSensitivity(PathSensitivity.NONE)
  systemProperty("docvault.catalogue", catalogue.path)
  testLogging {
    events("passed", "skipped", "failed")
    exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
  }
}
