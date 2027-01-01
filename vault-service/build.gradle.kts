import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.util.zip.ZipFile

plugins {
  id("docvault.quarkus-service")
  id("docvault.test-tier")
}

testTier { services() }

dependencies {
  implementation(project(":job-contract"))
  implementation(project(":pack-api"))
  implementation(project(":text-index"))
  implementation(project(":vault-crypto"))
  implementation(libs.agroal.pool)
  implementation(libs.aws.apache5.client)
  implementation(libs.aws.s3) {
    // The client for asynchronous calls. We make none, and it brings Netty classes of its own.
    exclude(group = "software.amazon.awssdk", module = "netty-nio-client")
  }
  implementation(libs.flyway.database.postgresql)
  implementation(libs.httpclient5)
  implementation(libs.postgresql)
  implementation(libs.quarkus.config.yaml)
  implementation(libs.quarkus.oidc)
  implementation(libs.quarkus.rest.jackson)
  implementation(libs.quarkus.smallrye.health)
  implementation(libs.quarkus.smallrye.openapi)

  // Only at run time: the core finds a pack by its ID and never names it (README, section 3.1).
  runtimeOnly(project(":pack-ch-zh-tax"))

  testImplementation(testFixtures(project(":pack-api")))
  testImplementation(libs.testcontainers)
}

// Testcontainers starts this image itself, so its digest must come from our list too.
val ryuk =
  providers
    .fileContents(layout.settingsDirectory.file("deploy/images.lock"))
    .asText
    .map { text -> text.lines().first { it.startsWith("ryuk ") }.substringAfterLast(' ') }

tasks.withType<Test>().configureEach {
  environment("TESTCONTAINERS_RYUK_CONTAINER_IMAGE", ryuk.get())
}

// CI runs the tests in three parts at the same time. Without this property all of them run.
val servicesPart: String? = providers.gradleProperty("servicesPart").orNull

// Some tests start the built service in a container, as an image does. It has its own /tmp in memory,
// so the files that the tests give to it are in another folder.
tasks.named<Test>("testServices") {
  inputs
    .dir(layout.settingsDirectory.dir("testdata/formats"))
    .withPropertyName("formatSamples")
    .withPathSensitivity(PathSensitivity.RELATIVE)
  // The writer of the corpus bundle makes the sample that job-contract tests against the schema.
  inputs
    .file(
      layout.settingsDirectory.file(
        "job-contract/src/test/resources/samples/corpus-bundle-good.json"
      )
    )
    .withPropertyName("corpusBundleSample")
    .withPathSensitivity(PathSensitivity.RELATIVE)
  dependsOn(tasks.named("quarkusBuild"))
  val jar = layout.buildDirectory.file("quarkus-app/quarkus-run.jar")
  systemProperty("docvault.service.jar", jar.get().asFile.path)
  systemProperty("java.io.tmpdir", temporaryDir.path)
  systemProperty("trial.waits", providers.gradleProperty("waits").get())
  if (providers.gradleProperty("shortIdle").isPresent) {
    systemProperty("sun.net.httpserver.idleInterval", "1")
    systemProperty("sun.net.httpserver.clockTick", "1")
  }

  if (servicesPart != null) {
    // Each row is a package and its part. Part 1 runs what has no row.
    val rows =
      providers
        .fileContents(layout.settingsDirectory.file("ci/java-services.parts"))
        .asText
        .get()
        .lines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { it.split(' ') }
    fun classes(rows: List<List<String>>) = rows.map { "docvault/service/${it.first()}/**" }
    when (servicesPart) {
      "1" -> exclude(classes(rows))
      "2",
      "3" -> include(classes(rows.filter { it.last() == servicesPart }))
      else -> throw GradleException("servicesPart is 1, 2 or 3")
    }
  }
}

/** Takes the OpenAPI file out of the built service and sorts its keys (docs/spec/03, section 16). */
abstract class OpenApiFile : DefaultTask() {
  @get:InputFile
  @get:PathSensitive(PathSensitivity.NONE)
  abstract val archive: RegularFileProperty

  @get:OutputFile abstract val file: RegularFileProperty

  @TaskAction
  fun write() {
    val made =
      ZipFile(archive.get().asFile).use { zip ->
        val entry = zip.getEntry("META-INF/quarkus-generated-openapi-doc.JSON")
        checkNotNull(entry) { "The built service holds no OpenAPI file" }
        zip.getInputStream(entry).use { it.readBytes().decodeToString() }
      }
    val text = JsonOutput.prettyPrint(JsonOutput.toJson(sorted(JsonSlurper().parseText(made))))
    // Two spaces for each level, as in our other JSON files.
    val lines = text.lines().map { it.drop(it.takeWhile { sign -> sign == ' ' }.length / 2) }
    file.get().asFile.writeText(lines.joinToString("\n", postfix = "\n"))
  }

  /** The order in a list has a meaning, so it stays. */
  private fun sorted(value: Any?): Any? =
    when (value) {
      is Map<*, *> -> value.entries.associate { "${it.key}" to sorted(it.value) }.toSortedMap()
      is List<*> -> value.map { sorted(it) }
      else -> value
    }
}

// ui/ makes its types from this file. ci/openapi-check.sh stops the build when it is old.
tasks.register<OpenApiFile>("openApiFile") {
  dependsOn(tasks.named("quarkusBuild"))
  archive = layout.buildDirectory.file("quarkus-app/quarkus/generated-bytecode.jar")
  file = layout.settingsDirectory.file("ui/src/api/openapi.json")
}
