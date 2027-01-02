package docvault.service.account;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Base64;

/**
 * Says to the page if this is still the login that it knows, and to LoginMarkFilter for which login
 * a file is (docs/spec/03, section 9). It names no person and opens nothing. It needs no key,
 * because the sid of Keycloak is random.
 */
final class LoginMark {

    private static final String USE = "docvault login mark v1";
    private static final String SEPARATOR = "\0";
    private static final int LENGTH = 16;

    private LoginMark() {}

    /** With the sub, two people never have the same mark, also if Keycloak uses a sid again. */
    static String of(Login login) {
        String input = String.join(SEPARATOR, USE, login.sub(), login.sid());
        byte[] mark = Arrays.copyOf(sha256().digest(input.getBytes(UTF_8)), LENGTH);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(mark);
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
