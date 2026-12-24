import docvault.gradle.TestTierExtension

plugins { java }

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

dependencies {
  testImplementation(platform(libs.findLibrary("junit-bom").get()))
  testImplementation(libs.findLibrary("junit-jupiter").get())
  testRuntimeOnly(libs.findLibrary("junit-launcher").get())

  // The annotation @Covers. The compiler drops it, so nobody needs it at run time. The small builds
  // in the tests of this plugin have no module "arch".
  if (path != ":arch" && rootProject.findProject(":arch") != null) {
    testCompileOnly(project(":arch"))
  }
}

// The tier task runs the tests. The standard task would run them a second time without a tier.
tasks.test { enabled = false }

val testTier = extensions.create<TestTierExtension>("testTier", project)

afterEvaluate {
  if (testTier.tier == null) throw GradleException("$project names no test tier")
}
