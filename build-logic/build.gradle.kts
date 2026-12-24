import com.diffplug.spotless.LineEnding

buildscript {
  dependencyLocking {
    lockAllConfigurations()
    lockMode = LockMode.STRICT
  }
}

plugins {
  `kotlin-dsl`
  alias(libs.plugins.spotless)
  alias(libs.plugins.errorprone)
}

fun marker(plugin: Provider<PluginDependency>): Provider<String> = plugin.map {
  "${it.pluginId}:${it.pluginId}.gradle.plugin:${it.version}"
}

dependencyLocking {
  lockAllConfigurations()
  lockMode = LockMode.STRICT
}

dependencies {
  implementation(marker(libs.plugins.spotless))
  implementation(marker(libs.plugins.errorprone))
  implementation(marker(libs.plugins.quarkus))
  errorprone(libs.errorprone.core)

  // The plugin of Quarkus asks for versions with known faults: GHSA-7hhh-6rmp-j9qf,
  // GHSA-p6pp-m3f8-5c89, GHSA-cxp5-3px4-pw24 and GHSA-wv8q-qhhj-9h54 in Jackson,
  // GHSA-6fmv-xxpf-w3cw in plexus-utils. ci/dependency-scan.sh finds them.
  implementation(platform(libs.jackson.bom))
  constraints { implementation(libs.plexus.utils) }

  testImplementation(platform(libs.junit.bom))
  testImplementation(libs.junit.jupiter)
  testRuntimeOnly(libs.junit.launcher)
}

// The same rules as in docvault.java-base. This build cannot use its own plugins.
kotlin { compilerOptions { allWarningsAsErrors = true } }

tasks.withType<JavaCompile>().configureEach {
  options.encoding = "UTF-8"
  options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}

spotless {
  lineEndings = LineEnding.UNIX
  java { googleJavaFormat(libs.versions.google.java.format.get()).aosp() }
  kotlin {
    target("src/**/*.kt")
    ktfmt(libs.versions.ktfmt.get()).googleStyle()
  }
  kotlinGradle {
    target("*.gradle.kts", "src/**/*.gradle.kts")
    ktfmt(libs.versions.ktfmt.get()).googleStyle()
  }
}

tasks.test {
  useJUnitPlatform()
  // The small builds of the tests use our catalogue and check the same hashes.
  for (name in listOf("libs.versions.toml", "verification-metadata.xml")) {
    val shared = file("../gradle/$name")
    inputs.file(shared).withPathSensitivity(PathSensitivity.NAME_ONLY)
    systemProperty("docvault.$name", shared.path)
  }
  testLogging {
    events("passed", "skipped", "failed")
    exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
  }
}
