// A test server. Other modules use it only as testImplementation, and no image holds it (T-ARC-31).
plugins {
  id("docvault.java-library")
  id("docvault.test-tier")
}

// The tests start a program of the JDK that makes the certificate, so they are not fast tests.
testTier { services() }
