package docvault.gradle

import org.gradle.api.Project

/** A library that gets a newer version than others ask for, because of a known security fault. */
data class Forced(val module: String, val version: String, val reason: String, val since: String)

// The forced versions of all modules (part 09, section 3.2). T-ARC-17 reads this list as text and
// fails after 180 days, because an old entry later keeps the version down. The form of an entry:
//   Forced("group:artifact", "0.0.0", reason = "advisory ID", since = "1970-01-01"),
val forcedVersions: List<Forced> =
  listOf(
    // The BOM of Quarkus 3.40.2.1 asks for 42.7.14.
    Forced(
      "org.postgresql:postgresql",
      "42.7.15",
      reason = "CVE-2026-134841 to CVE-2026-134848",
      since = "2026-12-24",
    ),
  )

fun Project.forceVersions(entries: List<Forced>) {
  configurations.configureEach {
    for (entry in entries) resolutionStrategy.force("${entry.module}:${entry.version}")
  }
}
