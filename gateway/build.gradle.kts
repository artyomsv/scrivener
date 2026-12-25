plugins {
  id("docvault.java-program")
  id("docvault.test-tier")
}

// The tests start servers, the program itself, and a program of the JDK that makes a certificate.
testTier { services() }

dependencies {
  implementation(project(":job-contract"))
  implementation(libs.jackson.core)
  testImplementation(project(":fake-ai"))
}

application { mainClass = "docvault.gateway.Gateway" }

tasks.named<Test>("testServices") {
  dependsOn(tasks.named("installDist"))
  val program = layout.buildDirectory.file("install/gateway/bin/gateway")
  systemProperty("docvault.gateway.program", program.get().asFile.path)
  // The JDK server closes a slow request after this many seconds. The real 300 are too long here.
  systemProperty("sun.net.httpserver.maxReqTime", "5")
}
