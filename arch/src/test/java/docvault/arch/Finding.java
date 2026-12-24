package docvault.arch;

/** One line that breaks a rule. */
record Finding(String path, int line, String text) {

    @Override
    public String toString() {
        return path + ":" + line + ": " + text;
    }
}
