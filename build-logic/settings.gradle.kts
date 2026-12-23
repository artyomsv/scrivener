pluginManagement {
  repositories {
    // The kotlin-dsl plugin is not on Maven Central. Nothing else may come from here.
    exclusiveContent {
      forRepository { gradlePluginPortal() }
      filter { includeGroupAndSubgroups("org.gradle.kotlin") }
    }
    mavenCentral()
  }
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
