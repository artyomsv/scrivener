import docvault.gradle.TestTierExtension

plugins { java }

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

dependencies {
  testImplementation(platform(libs.findLibrary("junit-bom").get()))
  testImplementation(libs.findLibrary("junit-jupiter").get())
  testRuntimeOnly(libs.findLibrary("junit-launcher").get())
}

// The tier task runs the tests. The standard task would run them a second time without a tier.
tasks.test { enabled = false }

val testTier = extensions.create<TestTierExtension>("testTier", project)

afterEvaluate {
  if (testTier.tier == null) throw GradleException("$project names no test tier")
}
