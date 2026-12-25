pluginManagement {
  repositories {
    // These plugins are not on Maven Central. Nothing else may come from here.
    exclusiveContent {
      forRepository { gradlePluginPortal() }
      filter {
        includeGroupAndSubgroups("org.gradle.kotlin")
        includeGroup("net.ltgt.errorprone")
        includeGroup("net.ltgt.gradle")
      }
    }
    // Only CI sets it: a copy of Maven Central, asked first, but not for our own names
    // (part 11, section 3, rule 8).
    System.getenv("DOCVAULT_MAVEN_MIRROR")?.let {
      maven(it) { content { excludeGroupByRegex("docvault.*") } }
    }
    mavenCentral()
  }
}

// Gradle reads only the hashes of the root build. Alone, this build would check no file.
if (gradle.parent == null) {
  throw GradleException("Start build-logic from the root folder: ./gradlew :build-logic:check")
}

dependencyResolutionManagement {
  repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
  repositories {
    // These plugins are not on Maven Central. Nothing else may come from here.
    exclusiveContent {
      forRepository { gradlePluginPortal() }
      filter {
        includeGroup("net.ltgt.errorprone")
        includeGroup("net.ltgt.gradle")
        includeModule("io.quarkus", "io.quarkus.gradle.plugin")
        includeModule("io.quarkus", "gradle-application-plugin")
      }
    }
    System.getenv("DOCVAULT_MAVEN_MIRROR")?.let {
      maven(it) { content { excludeGroupByRegex("docvault.*") } }
    }
    mavenCentral()
  }
  versionCatalogs { create("libs") { from(files("../gradle/libs.versions.toml")) } }
}

rootProject.name = "build-logic"
