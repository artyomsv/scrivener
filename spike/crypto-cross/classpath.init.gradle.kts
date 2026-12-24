// Writes the libraries of vault-crypto to a file, so the spike uses exactly the jars of the module.
// Gradle checks them with the lock file and gradle/verification-metadata.xml.
allprojects {
  tasks.register("spikeClasspath") {
    notCompatibleWithConfigurationCache("It reads the configurations of its project")
    doLast {
      val jars = project.configurations.getByName("runtimeClasspath").asPath
      File(System.getenv("SPIKE_CLASSPATH")).writeText(jars)
    }
  }
}
