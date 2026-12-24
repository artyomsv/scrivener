package docvault.service.log;

import java.util.regex.Pattern;

/** A full commit ID of this repository: 64 characters, because Git uses SHA-256 here. */
public record CommitId(String text) {

    private static final Pattern FULL = Pattern.compile("[0-9a-f]{64}");

    public CommitId {
        if (!FULL.matcher(text).matches()) {
            throw new IllegalArgumentException("A commit ID has 64 hexadecimal characters");
        }
    }

    String shortForm() {
        return text.substring(0, 12);
    }
}
