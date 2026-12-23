package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import com.google.crypto.tink.HybridDecrypt;
import com.google.crypto.tink.HybridEncrypt;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.RegistryConfiguration;
import com.google.crypto.tink.hybrid.HpkeParameters;
import com.google.crypto.tink.hybrid.HybridConfig;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import org.junit.jupiter.api.Test;

/** Suite 1 needs this HPKE form of Tink. The test shows that it works on our Java version. */
class HpkeOnThisJavaTest {

    @Test
    void opensWhatItSealed() throws GeneralSecurityException {
        HybridConfig.register();
        HpkeParameters parameters =
                HpkeParameters.builder()
                        .setKemId(HpkeParameters.KemId.DHKEM_X25519_HKDF_SHA256)
                        .setKdfId(HpkeParameters.KdfId.HKDF_SHA256)
                        .setAeadId(HpkeParameters.AeadId.AES_256_GCM)
                        .setVariant(HpkeParameters.Variant.NO_PREFIX)
                        .build();
        KeysetHandle keys = KeysetHandle.generateNew(parameters, RegistryConfiguration.get());
        HybridEncrypt seal =
                keys.getPublicKeysetHandle()
                        .getPrimitive(RegistryConfiguration.get(), HybridEncrypt.class);
        HybridDecrypt open = keys.getPrimitive(RegistryConfiguration.get(), HybridDecrypt.class);
        byte[] text = "TEST-text".getBytes(StandardCharsets.UTF_8);
        byte[] info = "TEST-info".getBytes(StandardCharsets.UTF_8);

        assertArrayEquals(text, open.decrypt(seal.encrypt(text, info), info));
    }
}
