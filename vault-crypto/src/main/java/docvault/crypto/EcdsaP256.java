package docvault.crypto;

import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.InvalidKeyException;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.SignatureException;
import java.security.interfaces.ECKey;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.EllipticCurve;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

/**
 * ECDSA with P-256 and SHA-256 of the JDK. A signature is r and s with 32 bytes each, so it has one
 * size and one spelling. The form with ASN.1 has several sizes.
 */
final class EcdsaP256 {

    static final int SIGNATURE_SIZE = 64;

    private static final String ALGORITHM = "SHA256withECDSAinP1363Format";

    private static final EllipticCurve CURVE = curve();

    private EcdsaP256() {}

    static byte[] sign(ECPrivateKey key, byte[] text) {
        try {
            Signature signature = Signature.getInstance(ALGORITHM);
            signature.initSign(key);
            signature.update(text);
            return signature.sign();
        } catch (InvalidKeyException e) {
            throw new IllegalArgumentException("The private key is not valid", e);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("This Java cannot sign", e);
        }
    }

    static boolean verify(ECPublicKey key, byte[] text, byte[] value) {
        if (value.length != SIGNATURE_SIZE) {
            return false;
        }
        try {
            Signature signature = Signature.getInstance(ALGORITHM);
            signature.initVerify(key);
            signature.update(text);
            return signature.verify(value);
        } catch (SignatureException e) {
            return false;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("This Java cannot check a signature", e);
        }
    }

    /** Reads the form PKCS #8. */
    static ECPrivateKey privateKey(byte[] encoded) {
        try {
            return onCurve((ECPrivateKey) keys().generatePrivate(new PKCS8EncodedKeySpec(encoded)));
        } catch (InvalidKeySpecException e) {
            throw new IllegalArgumentException("This is no private key for ECDSA", e);
        }
    }

    /** Reads the form of X.509 (SubjectPublicKeyInfo). */
    static ECPublicKey publicKey(byte[] encoded) {
        try {
            return onCurve((ECPublicKey) keys().generatePublic(new X509EncodedKeySpec(encoded)));
        } catch (InvalidKeySpecException e) {
            throw new IllegalArgumentException("This is no public key for ECDSA", e);
        }
    }

    private static <T extends ECKey> T onCurve(T key) {
        if (!key.getParams().getCurve().equals(CURVE)) {
            throw new IllegalArgumentException("The key is not for P-256");
        }
        return key;
    }

    private static KeyFactory keys() {
        try {
            return KeyFactory.getInstance("EC");
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("This Java has no elliptic curves", e);
        }
    }

    private static EllipticCurve curve() {
        try {
            AlgorithmParameters parameters = AlgorithmParameters.getInstance("EC");
            parameters.init(new ECGenParameterSpec("secp256r1"));
            return parameters.getParameterSpec(ECParameterSpec.class).getCurve();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("This Java has no P-256", e);
        }
    }
}
