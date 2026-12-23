plugins {
  id("docvault.java-library")
  id("docvault.test-tier")
}

testTier { fast() }

dependencies { api(libs.tink) }
