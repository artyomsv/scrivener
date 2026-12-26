package docvault.service.content;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Checks that more than one form needs. A message never shows a value. */
public final class ContentRules {

    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");

    private ContentRules() {}

    /** Lower-case hex only. So two texts of the same hash are always equal. */
    public static void sha256(String value) {
        if (!SHA_256.matcher(value).matches()) {
            throw new IllegalArgumentException("not a SHA-256 in lower-case hex");
        }
    }

    public static void noneTwice(List<String> ids) {
        if (Set.copyOf(ids).size() != ids.size()) {
            throw new IllegalArgumentException("an ID is there twice");
        }
    }
}
