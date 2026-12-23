plugins {
  id("docvault.java-base")
  application
}

// Part 09, section 7.3. The memory share is not here, because each program has its own.
application {
  applicationDefaultJvmArgs =
    listOf(
      "-XX:+ExitOnOutOfMemoryError",
      "-XX:-HeapDumpOnOutOfMemoryError",
      "-XX:+DisableAttachMechanism",
      "-XX:-CreateCoredumpOnCrash",
      "-XX:-UsePerfData",
      "-XX:ErrorFile=/tmp/java_error.log",
      "-Djava.io.tmpdir=/tmp",
    )
}
