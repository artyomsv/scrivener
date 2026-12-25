plugins {
  id("docvault.java-library")
  id("docvault.test-tier")
}

testTier { fast() }

dependencies {
  api(project(":pack-api"))

  testImplementation(testFixtures(project(":pack-api")))
}
