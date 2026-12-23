import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;

/** Text form of part 01, section 7.1. */
final class VaultCode {
    static final String VAULT_CODE = "VAULT_CODE";
    static final String RECOVERY_KEY = "RECOVERY_KEY";
    private static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";

    private VaultCode() {}

    static String write(byte[] secret, String kind) throws GeneralSecurityException {
        String characters = base32(secret, 32) + checkGroup(secret, kind);
        return String.join("-", characters.split("(?<=\\G.{4})"));
    }

    /** Reads only the exact form that write makes. The rules for entered text are the work of the browser. */
    static byte[] read(String code, String kind) throws GeneralSecurityException {
        String characters = code.replace("-", "");
        BigInteger value = BigInteger.ZERO;
        for (char character : characters.substring(0, 32).toCharArray()) {
            value = value.shiftLeft(5).or(BigInteger.valueOf(ALPHABET.indexOf(character)));
        }
        byte[] withSign = Hpke.concat(new byte[20], value.toByteArray());
        byte[] secret = Arrays.copyOfRange(withSign, withSign.length - 20, withSign.length);
        if (!write(secret, kind).equals(code)) {
            throw new GeneralSecurityException("Code refused");
        }
        return secret;
    }

    private static String checkGroup(byte[] secret, String kind) throws GeneralSecurityException {
        String label = kind.equals(VAULT_CODE) ? "docvault vault code check v1" : "docvault recovery check v1";
        MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
        sha256.update(Hpke.ascii(label));
        return base32(Arrays.copyOf(sha256.digest(secret), 5), 8).substring(0, 4);
    }

    /** Highest bits first. The number of bits must be 5 times the number of characters. */
    private static String base32(byte[] bytes, int characters) {
        BigInteger value = new BigInteger(1, bytes);
        StringBuilder text = new StringBuilder();
        for (int i = characters - 1; i >= 0; i--) {
            text.append(ALPHABET.charAt(value.shiftRight(5 * i).intValue() & 31));
        }
        return text.toString();
    }
}
