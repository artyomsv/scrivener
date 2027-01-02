import com.diffplug.spotless.LineEnding
import docvault.gradle.forceVersions
import docvault.gradle.forcedVersions

plugins {
  java
  id("com.diffplug.spotless")
  id("net.ltgt.errorprone")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

java {
  toolchain {
    languageVersion = JavaLanguageVersion.of(libs.findVersion("java").get().requiredVersion)
  }
}

// Strict: a module without a lock file stops too, not only a library without an entry.
dependencyLocking {
  lockAllConfigurations()
  lockMode = LockMode.STRICT
}

forceVersions(forcedVersions)

dependencies { errorprone(libs.findLibrary("errorprone-core").get()) }

tasks.withType<JavaCompile>().configureEach {
  options.encoding = "UTF-8"
  options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}

// Two builds of one commit must give the same bytes.
tasks.withType<AbstractArchiveTask>().configureEach {
  isPreserveFileTimestamps = false
  isReproducibleFileOrder = true
}

// No ratchetFrom and no line endings from Git: JGit cannot read a SHA-256 repository.
spotless {
  lineEndings = LineEnding.UNIX
  java { googleJavaFormat(libs.findVersion("google-java-format").get().requiredVersion).aosp() }
}
