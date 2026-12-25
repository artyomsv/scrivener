package docvault.crypto;

import java.security.GeneralSecurityException;
import java.security.spec.AlgorithmParameterSpec;
import javax.crypto.KDF;
import javax.crypto.spec.HKDFParameterSpec;

/** HKDF of suite 1 (part 01, section 3): SHA-256, an empty salt and 32 bytes of output. */
final class Hkdf {

    static final String ALGORITHM = "HKDF-SHA256";

    private Hkdf() {}

    static byte[] derive(byte[] input, byte[] info) {
        AlgorithmParameterSpec parameters =
                HKDFParameterSpec.ofExtract().addIKM(input).thenExpand(info, KeyBytes.SIZE);
        try {
            return KDF.getInstance(ALGORITHM).deriveData(parameters);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("This Java has no " + ALGORITHM, e);
        }
    }
}
