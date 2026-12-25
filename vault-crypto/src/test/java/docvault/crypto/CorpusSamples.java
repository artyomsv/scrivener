package docvault.crypto;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import docvault.crypto.CorpusContent.Release;
import docvault.crypto.CorpusContent.SignedVersion;
import docvault.crypto.CorpusContent.Version;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/** The contents S1 to S3 of the file corpus-signature.json, and new keys as PEM texts. */
final class CorpusSamples {

    static final Version VERSION =
            version(
                    OptionalInt.of(1970),
                    Optional.of(LocalDate.EPOCH),
                    Optional.of(LocalDate.EPOCH),
                    Optional.of("TEST-need"));

    static final Version WITHOUT_OPTIONAL_FIELDS =
            version(OptionalInt.empty(), Optional.empty(), Optional.empty(), Optional.empty());

    private static final JsonObject FILE = read();

    /** The versions are not in the order of their IDs. */
    static final Release RELEASE =
            new Release(
                    uuid("00000000-0000-4000-8000-000000000008"),
                    1,
                    List.of(
                            new SignedVersion(
                                    uuid("80000000-0000-4000-8000-000000000001"),
                                    Vectors.HEX.parseHex("544553542d7369676e6174757265")),
                            new SignedVersion(
                                    uuid("00000000-0000-4000-8000-000000000006"),
                                    value("S1", "signature")),
                            new SignedVersion(
                                    uuid("00000000-0000-4000-7000-000000000009"),
                                    value("S2", "signature"))),
                    Samples.counting(0, 32));

    private CorpusSamples() {}

    static byte[] value(String id, String name) {
        for (JsonElement entry : FILE.getAsJsonArray("values")) {
            if (entry.getAsJsonObject().get("id").getAsString().equals(id)) {
                return Vectors.HEX.parseHex(entry.getAsJsonObject().get(name).getAsString());
            }
        }
        throw new IllegalArgumentException(id);
    }

    static CorpusPublicKey publicKey() {
        return CorpusPublicKey.of(Vectors.HEX.parseHex(FILE.get("public").getAsString()));
    }

    static String publicKeyId() {
        return FILE.get("publicId").getAsString();
    }

    static KeyPair newPair(String curve) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec(curve));
            return generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static CorpusSigningKey newKey() {
        KeyPair pair = newPair("secp256r1");
        return CorpusSigningKey.ofPem(privatePem(pair) + publicPem(pair));
    }

    static String privatePem(KeyPair pair) {
        return pem("PRIVATE KEY", pair.getPrivate().getEncoded());
    }

    static String publicPem(KeyPair pair) {
        return pem("PUBLIC KEY", pair.getPublic().getEncoded());
    }

    private static String pem(String type, byte[] content) {
        String text = Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(content);
        return "-----BEGIN " + type + "-----\n" + text + "\n-----END " + type + "-----\n";
    }

    static Version withNeed(Optional<String> needId) {
        return version(OptionalInt.empty(), Optional.empty(), Optional.empty(), needId);
    }

    private static Version version(
            OptionalInt validToYear,
            Optional<LocalDate> validFrom,
            Optional<LocalDate> validTo,
            Optional<String> needId) {
        return new Version(
                uuid("00000000-0000-4000-8000-000000000006"),
                uuid("00000000-0000-4000-8000-000000000007"),
                "TEST-publisher",
                "TEST-title",
                "https://TEST.invalid/",
                "TEST",
                1970,
                validToYear,
                validFrom,
                validTo,
                LocalDate.EPOCH,
                needId,
                Samples.counting(0, 32),
                1,
                1,
                Samples.counting(0, 32));
    }

    private static UUID uuid(String text) {
        return UUID.fromString(text);
    }

    private static JsonObject read() {
        try {
            String text = Files.readString(Path.of("src/test/vectors/corpus-signature.json"));
            return JsonParser.parseString(text).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
