plugins {
  id("docvault.java-library")
  id("docvault.test-tier")
  `java-test-fixtures`
}

testTier { fast() }

dependencies {
  api(project(":job-contract"))
  // The contract test for all arms gives back tests of JUnit.
  testFixturesApi(platform(libs.junit.bom))
  testFixturesApi(libs.junit.jupiter)
}

// TEST- planted fault: other bytes in each build
tasks.jar { manifest { attributes("TEST-time" to System.nanoTime()) } }
