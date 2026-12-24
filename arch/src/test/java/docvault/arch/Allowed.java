package docvault.arch;

/** An exception from a rule: lines of one file that hold this text. */
record Allowed(String path, String text, String reason) {

    boolean permits(Finding finding) {
        return finding.path().equals(path) && finding.text().contains(text);
    }
}
