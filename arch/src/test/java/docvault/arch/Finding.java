package docvault.arch;

/** One line that breaks a rule. */
record Finding(String path, int line, String text) {

    /** The line is found by the place in the content of the file. */
    static Finding at(String path, String content, int place, String text) {
        long before = content.substring(0, place).chars().filter(sign -> sign == '\n').count();
        return new Finding(path, Math.toIntExact(before) + 1, text);
    }

    @Override
    public String toString() {
        return path + ":" + line + ": " + text;
    }
}
