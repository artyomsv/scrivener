package docvault.arch;

/** A file that breaks a rule. The rule must report this path. */
record PlantedFault(String path, String text) {}
