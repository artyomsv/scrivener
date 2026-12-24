pluginManagement {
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
  includeBuild("build-logic")
}

dependencyResolutionManagement {
  repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
  repositories { mavenCentral() }
}

rootProject.name = "docvault"

include("vault-crypto", "job-contract", "text-index", "vault-service", "fake-ai", "arch")
