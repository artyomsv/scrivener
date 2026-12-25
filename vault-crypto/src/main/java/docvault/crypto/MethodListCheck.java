package docvault.crypto;

import java.security.MessageDigest;
import java.util.Arrays;

/**
 * The check value of part 01, section 6.2. Only somebody with the vault key can make it. So a
 * person who can only write to the database cannot change the list.
 */
final class MethodListCheck {

    private MethodListCheck() {}

    static byte[] of(KeyBytes vaultKey, MethodList list) {
        try (KeyBytes key = Derivations.methodListKey(vaultKey, list.vaultId(), list.epoch())) {
            byte[] copy = key.copy();
            try {
                return HmacSha256.of(copy, list.message());
            } finally {
                Arrays.fill(copy, (byte) 0);
            }
        }
    }

    /** Compares in constant time. */
    static boolean matches(KeyBytes vaultKey, MethodList list, byte[] check) {
        return MessageDigest.isEqual(of(vaultKey, list), check);
    }
}
