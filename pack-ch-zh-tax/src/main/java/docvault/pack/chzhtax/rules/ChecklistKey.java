package docvault.pack.chzhtax.rules;

import java.util.Optional;
import java.util.UUID;

/**
 * What makes an item of the checklist different from the others of its row.
 *
 * @param personId for a row without persons the one with the role PRIMARY
 * @param issuer in the folded form. Empty for a row without issuers
 */
// holds content
record ChecklistKey(Optional<UUID> personId, String issuer) {

    private static final int LENGTH = 12;

    /**
     * The mark "not needed" is stored by this ID, so it holds nothing that another paper changes,
     * and no name. A pack may use no other hash than this one (README, section 16, rule 14).
     */
    String id(ChecklistRow row) {
        String text = personId.map(UUID::toString).orElse("") + "|" + issuer;
        String hash = UUID.nameUUIDFromBytes(bytes(text)).toString().replace("-", "");
        return ChecklistRules.PREFIX + row.id() + "." + hash.substring(0, LENGTH);
    }

    /** Two bytes per letter, so the character set of the computer does not count. */
    private static byte[] bytes(String text) {
        byte[] bytes = new byte[2 * text.length()];
        for (int place = 0; place < text.length(); place++) {
            bytes[2 * place] = (byte) (text.charAt(place) >> Byte.SIZE);
            bytes[2 * place + 1] = (byte) text.charAt(place);
        }
        return bytes;
    }

    @Override
    public String toString() {
        return "ChecklistKey[issuer " + issuer.length() + "]";
    }
}
