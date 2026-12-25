package docvault.stack;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.security.SecureRandom;
import java.util.HexFormat;

/** A text that must not appear in a place. Reports show only its name. */
record Marker(String name, String text) {

    /** A shorter text would be found by chance. */
    private static final int SHORTEST = 12;

    private static final SecureRandom RANDOM = new SecureRandom();

    Marker {
        if (text.getBytes(UTF_8).length < SHORTEST) {
            throw new IllegalArgumentException("The marker " + name + " is too short");
        }
    }

    /** A new marker of part 10, section 3: CANARY, the area and 16 random characters. */
    static Marker fresh(String area) {
        byte[] random = new byte[8];
        RANDOM.nextBytes(random);
        return new Marker(area, "CANARY-" + area + "-" + HexFormat.of().formatHex(random));
    }
}
