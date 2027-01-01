package docvault.stack;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.ContentPart;
import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.Suite1;
import docvault.stack.LockedRecord.Kind;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** What T-CPY-02 takes out of a stolen copy. It needs no stack. */
@Tag("search")
@Covers("NFR-03")
class StolenValuesTest {

    /** As many bytes as the key for HS512 that Keycloak makes for a realm. */
    private static final int LONG_SECRET = 128;

    private static final Suite1 SUITE = new Suite1();

    @Test
    void aKeyIsTakenOutOfEachForm() {
        byte[] key = PlantedKey.random(32);

        PlantedKey.forms(key)
                .forEach(
                        (form, content) ->
                                assertTrue(
                                        valuesOf(content)
                                                .all()
                                                .anyMatch(value -> Arrays.equals(value, key)),
                                        form));
    }

    /** A server could make a key of a secret of any length. */
    @Test
    void aKeyThatIsMadeOfALongSecretOpensItsRecord() {
        byte[] secret = PlantedKey.random(LONG_SECRET);
        LockedRecord record = lockedWith(Hkdf.label("session-lock").of(secret));
        Map<String, byte[]> forms =
                Map.of(
                        "raw", secret,
                        "column with bytes", text("\\x" + HexFormat.of().formatHex(secret)),
                        "Base64 of an address", text(PlantedKey.base64(secret)),
                        "NAME=Base64", text("TEST_KEY=" + PlantedKey.base64(secret)));

        forms.forEach(
                (form, content) ->
                        assertEquals(
                                Set.of(record.name()),
                                new Thief(List.of(record)).open(valuesOf(content)),
                                form));
    }

    /** The result comes from the HKDF of OpenSSL, for the bytes 0 to 127 and an empty salt. */
    @Test
    void theDerivationReadsEachByteOfALongSecret() {
        byte[] secret = new byte[LONG_SECRET];
        for (int index = 0; index < secret.length; index++) {
            secret[index] = (byte) index;
        }

        assertEquals(
                "42ae542738d76befdf889b6dd9c7f1ef3ae4defc029a2bcbdd9107b0d497e9af",
                HexFormat.of().formatHex(Hkdf.label("session-lookup").of(secret)));
    }

    private static LockedRecord lockedWith(byte[] key) {
        UUID vault = new UUID(0, 1);
        LockContext context =
                new LockContext.Content(vault, "period", new UUID(0, 2), ContentPart.CONTENT, 1);
        byte[] envelope;
        try (KeyBytes bytes = KeyBytes.copyOf(key)) {
            envelope = SUITE.lock(bytes, text("TEST"), context);
        }
        return new LockedRecord(
                Kind.CONTENT,
                "vault.test 1 locked_content",
                vault,
                Optional.empty(),
                tried -> SUITE.open(tried, envelope, context));
    }

    private static StolenValues valuesOf(byte[] content) {
        StolenValues values = new StolenValues();
        values.add(content);
        return values;
    }

    private static byte[] text(String text) {
        return text.getBytes(UTF_8);
    }
}
