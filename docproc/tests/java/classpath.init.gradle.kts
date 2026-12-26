// Writes the place of the classes of vault-crypto and job-contract, and of their libraries, to a file.
// So the cross test (tests/test_cross.py) uses exactly what the modules build. Gradle checks each
// library with the lock file and with gradle/verification-metadata.xml.
allprojects {
  tasks.register("writeClasspath") {
    notCompatibleWithConfigurationCache("It reads the settings of its project")
    dependsOn("classes")
    doLast {
      val sources = project.extensions.getByType<SourceSetContainer>()
      File(System.getenv("CLASSPATH_FOLDER"), project.name)
        .writeText(sources.getByName("main").runtimeClasspath.asPath)
    }
  }
}
