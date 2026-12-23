plugins {
  id("docvault.java-base")
  id("docvault.test-tier")
}

testTier { fast() }

// The rules can read only the files in this list. So each file that a rule reads is an input of the
// task, and a change in it starts the tests again. Gradle itself leaves out .git, .gitignore and
// .gitattributes. All other names except the last are in .gitignore too.
val scannedFiles = fileTree(rootDir) {
  exclude("**/build", "**/.gradle", "**/.kotlin", "**/node_modules", "**/dist", "**/.vite")
  exclude("**/__pycache__", "**/.*_cache", "**/.venv", "**/coverage", "**/test-results")
  exclude("**/playwright-report", "**/.idea", "**/.vscode", "**/.quarkus", "**/*.log")
  exclude("**/.env", "private", ".handoff", "HANDOFF.md", "deploy/local/secrets")
  exclude(".claude/settings.local.json", ".claude/worktrees")
}

class ScannedFiles(
  @get:InputFiles
  @get:IgnoreEmptyDirectories
  @get:PathSensitive(PathSensitivity.RELATIVE)
  val files: FileTree,
  @get:Internal val root: File,
  @get:Internal val list: Provider<RegularFile>,
) : CommandLineArgumentProvider {
  override fun asArguments(): Iterable<String> {
    val target = list.get().asFile
    val paths = files.files.map { it.relativeTo(root).invariantSeparatorsPath }.sorted()
    target.parentFile.mkdirs()
    target.writeText(paths.joinToString("\n"))
    return listOf("-Ddocvault.arch.root=$root", "-Ddocvault.arch.files=$target")
  }
}

tasks.named<Test>("testFast") {
  jvmArgumentProviders.add(
    ScannedFiles(scannedFiles, rootDir, layout.buildDirectory.file("tmp/scanned-files.txt"))
  )
}
