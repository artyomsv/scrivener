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
    // This plugin is not on Maven Central. Nothing else may come from here.
    exclusiveContent {
      forRepository { gradlePluginPortal() }
      filter {
        includeGroup("net.ltgt.errorprone")
        includeGroup("net.ltgt.gradle")
      }
    }
    mavenCentral()
  }
  versionCatalogs { create("libs") { from(files("../gradle/libs.versions.toml")) } }
}

rootProject.name = "build-logic"
