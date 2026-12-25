package docvault.pack.chzhtax;

import java.util.regex.Pattern;

/** IDs and text keys of this pack. All start with its ID (docs/spec/README, section 16). */
final class Names {

    private static final String PACK_ID = "ch-zh-tax";

    private static final Pattern PLACE = Pattern.compile("\\{([a-z0-9_]+)\\}");

    private Names() {}

    static String id(String shortId) {
        return PACK_ID + "." + shortId;
    }

    /** The groups are those of docs/spec/07, section 20. */
    static String key(String group, String shortId) {
        return id(group + "." + shortId);
    }

    /** Writes the ID for each short ID in braces. An answer must hold the ID in full. */
    static String withIds(String text) {
        return PLACE.matcher(text).replaceAll(place -> id(place.group(1)));
    }
}
