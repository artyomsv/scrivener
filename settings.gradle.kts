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
    // Only CI sets it: a copy of Maven Central, asked first, but not for our own names
    // (part 11, section 3, rule 8).
    System.getenv("DOCVAULT_MAVEN_MIRROR")?.let {
      maven(it) { content { excludeGroupByRegex("docvault.*") } }
    }
    mavenCentral()
  }
  includeBuild("build-logic")
}

dependencyResolutionManagement {
  repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
  repositories {
    System.getenv("DOCVAULT_MAVEN_MIRROR")?.let {
      maven(it) { content { excludeGroupByRegex("docvault.*") } }
    }
    mavenCentral()
  }
}

rootProject.name = "docvault"

include(
  "vault-crypto",
  "job-contract",
  "pack-api",
  "pack-ch-zh-tax",
  "sandbox-api",
  "text-index",
  "vault-service",
  "fake-ai",
  "gateway",
  "stack-tests",
  "arch",
)
