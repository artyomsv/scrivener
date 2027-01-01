package docvault.service.ops;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

/** The key of the {@link TestIssuer}, new for each start. It signs tokens as Keycloak does. */
public final class TestTokenKey {

    private static final Base64.Encoder BASE64 = Base64.getUrlEncoder().withoutPadding();

    private final KeyPair pair;

    TestTokenKey() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            pair = generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No test key", e);
        }
    }

    /**
     * A login code that brings its own claims, so the issuer needs no list of people. Both texts
     * are fields of JSON without the brackets, for example {@code "sub": "TEST-a"}.
     */
    public static String code(String idToken, String accessToken) {
        return "TEST-" + encode(utf8(idToken)) + "." + encode(utf8(accessToken));
    }

    /** For this code, the issuer reads the request and ends the connection without an answer. */
    public static String lostCode() {
        return "TEST-lost-answer";
    }

    static String decode(String claims) {
        return new String(Base64.getUrlDecoder().decode(claims), StandardCharsets.UTF_8);
    }

    String publicKeys() {
        ECPublicKey key = (ECPublicKey) pair.getPublic();
        return """
        {"keys": [{"kty": "EC", "crv": "P-256", "use": "sig", "alg": "ES256",
          "kid": "TEST-key", "x": "%s", "y": "%s"}]}
        """
                .formatted(
                        coordinate(key.getW().getAffineX()), coordinate(key.getW().getAffineY()));
    }

    String sign(String claims) throws GeneralSecurityException {
        String header = "{\"alg\": \"ES256\", \"typ\": \"JWT\", \"kid\": \"TEST-key\"}";
        String content = encode(utf8(header)) + "." + encode(utf8(claims));
        Signature signature = Signature.getInstance("SHA256withECDSAinP1363Format");
        signature.initSign(pair.getPrivate());
        signature.update(utf8(content));
        return content + "." + encode(signature.sign());
    }

    /** Exactly 32 bytes. BigInteger can give one more for the sign, or fewer. */
    private static String coordinate(BigInteger value) {
        byte[] bytes = value.toByteArray();
        byte[] result = new byte[32];
        int length = Math.min(bytes.length, result.length);
        System.arraycopy(bytes, bytes.length - length, result, result.length - length, length);
        return encode(result);
    }

    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static String encode(byte[] bytes) {
        return BASE64.encodeToString(bytes);
    }
}
