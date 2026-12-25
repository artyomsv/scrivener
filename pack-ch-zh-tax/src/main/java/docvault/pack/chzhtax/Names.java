package docvault.pack.chzhtax;

/** IDs and text keys of this pack. All start with its ID (docs/spec/README, section 16). */
final class Names {

    private static final String PACK_ID = "ch-zh-tax";

    private Names() {}

    static String id(String shortId) {
        return PACK_ID + "." + shortId;
    }

    /** The groups are those of docs/spec/07, section 20. */
    static String key(String group, String shortId) {
        return id(group + "." + shortId);
    }
}
