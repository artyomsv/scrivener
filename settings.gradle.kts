pluginManagement {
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
    mavenCentral()
  }
  includeBuild("build-logic")
}

dependencyResolutionManagement {
  repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
  repositories { mavenCentral() }
}

rootProject.name = "docvault"

include(
  "vault-crypto",
  "job-contract",
  "pack-api",
  "text-index",
  "vault-service",
  "fake-ai",
  "gateway",
  "arch",
)
// TEST- another name of the cache, removed again in the next commit.
