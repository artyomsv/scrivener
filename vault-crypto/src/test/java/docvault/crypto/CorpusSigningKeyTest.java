package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.CorpusContent.SignedVersion;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.security.KeyPair;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

@Covers({"FR-51", "NFR-06"})
class CorpusSigningKeyTest {

    private static final KeyPair PAIR = CorpusSamples.newPair("secp256r1");
    private static final KeyPair OTHER = CorpusSamples.newPair("secp256r1");

    @ParameterizedTest(name = "{0}")
    @MethodSource("docvault.crypto.CorpusTextTest#contents")
    void acceptsTheSignatureOfAnotherProgram(String id, CorpusContent content) {
        byte[] signature = CorpusSamples.value(id, "signature");

        assertTrue(CorpusSamples.publicKey().hasSigned(content, signature));
        assertFalse(CorpusSamples.newKey().publicKey().hasSigned(content, signature));
    }

    /** One case for each field. The list comes from the records, so a new field needs no test. */
    static Stream<Arguments> changedFields() throws ReflectiveOperationException {
        List<Arguments> cases = new ArrayList<>();
        for (CorpusContent content : List.of(CorpusSamples.VERSION, CorpusSamples.RELEASE)) {
            RecordComponent[] fields = content.getClass().getRecordComponents();
            for (int place = 0; place < fields.length; place++) {
                Object[] values = new Object[fields.length];
                for (int field = 0; field < fields.length; field++) {
                    values[field] = fields[field].getAccessor().invoke(content);
                }
                values[place] = changed(values[place]);
                CorpusContent other =
                        (CorpusContent)
                                content.getClass().getDeclaredConstructors()[0].newInstance(values);
                cases.add(Arguments.of(fields[place].getName(), content, other));
            }
        }
        return cases.stream();
    }

    private static Object changed(Object value) {
        return switch (value) {
            case UUID id -> new UUID(id.getMostSignificantBits(), ~id.getLeastSignificantBits());
            case String text -> text + ".";
            case Integer number -> number + 1;
            case OptionalInt year -> OptionalInt.of(year.getAsInt() + 1);
            case LocalDate date -> date.plusDays(1);
            case Optional<?> field -> field.map(CorpusSigningKeyTest::changed);
            case byte[] bytes -> changedBytes(bytes);
            case List<?> versions -> versions.subList(1, versions.size());
            default -> throw new IllegalStateException("No change for " + value.getClass());
        };
    }

    private static byte[] changedBytes(byte[] bytes) {
        byte[] other = bytes.clone();
        other[other.length - 1] ^= 1;
        return other;
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("changedFields")
    void aChangeOfEachFieldBreaksTheSignature(
            String field, CorpusContent content, CorpusContent other) {
        CorpusSigningKey key = CorpusSamples.newKey();
        byte[] signature = key.sign(content);

        assertTrue(key.publicKey().hasSigned(content, signature), field);
        assertFalse(key.publicKey().hasSigned(other, signature), field);
    }

    @Test
    void aMissingOptionalFieldBreaksTheSignatureToo() {
        CorpusSigningKey key = CorpusSamples.newKey();
        byte[] signature = key.sign(CorpusSamples.VERSION);

        assertFalse(key.publicKey().hasSigned(CorpusSamples.WITHOUT_OPTIONAL_FIELDS, signature));
    }

    @Test
    void theSignatureAndTheIdOfEachVersionOfAReleaseAreSigned() {
        CorpusSigningKey key = CorpusSamples.newKey();
        CorpusContent.Release release = CorpusSamples.RELEASE;
        byte[] signature = key.sign(release);
        List<SignedVersion> versions = release.versions();
        for (int place = 0; place < versions.size(); place++) {
            SignedVersion version = versions.get(place);
            for (SignedVersion other :
                    List.of(
                            new SignedVersion(new UUID(0, 1), version.signature()),
                            new SignedVersion(
                                    version.versionId(), changedBytes(version.signature())))) {
                List<SignedVersion> changed = new ArrayList<>(versions);
                changed.set(place, other);

                assertFalse(
                        key.publicKey().hasSigned(with(changed), signature), String.valueOf(place));
            }
        }
        assertTrue(key.publicKey().hasSigned(with(versions.reversed()), signature));
    }

    private static CorpusContent.Release with(List<SignedVersion> versions) {
        CorpusContent.Release release = CorpusSamples.RELEASE;
        return new CorpusContent.Release(
                release.releaseId(), release.number(), versions, release.bundleSha256());
    }

    @Test
    void aPublicKeyComesBackFromItsBytesAndHasAnId() {
        CorpusPublicKey key = CorpusSamples.publicKey();

        assertEquals(CorpusSamples.publicKeyId(), key.id());
        assertArrayEquals(key.encoded(), CorpusPublicKey.of(key.encoded()).encoded());
    }

    @Test
    void readsAPublicKeyOfAFile() {
        CorpusPublicKey key = CorpusPublicKey.ofPem(CorpusSamples.publicPem(PAIR));

        assertArrayEquals(PAIR.getPublic().getEncoded(), key.encoded());
    }

    static Stream<String> badKeyPairs() {
        String privateKey = CorpusSamples.privatePem(PAIR);
        String publicKey = CorpusSamples.publicPem(PAIR);
        KeyPair large = CorpusSamples.newPair("secp384r1");
        return Stream.of(
                "",
                privateKey,
                publicKey,
                privateKey + CorpusSamples.publicPem(OTHER),
                privateKey + CorpusSamples.privatePem(OTHER) + publicKey,
                privateKey + publicKey + CorpusSamples.publicPem(OTHER),
                privateKey.replace("PRIVATE", "EC PRIVATE") + publicKey,
                CorpusSamples.privatePem(large) + CorpusSamples.publicPem(large));
    }

    @ParameterizedTest(name = "case {index}")
    @MethodSource("badKeyPairs")
    void aTextWithoutExactlyOnePairIsRefused(String text) {
        assertThrows(IllegalArgumentException.class, () -> CorpusSigningKey.ofPem(text));
    }

    /** An old private key that stays on the server could still sign. */
    @Test
    void aPrivateKeyIsNoOldPublicKey() {
        String text = CorpusSamples.privatePem(PAIR) + CorpusSamples.publicPem(PAIR);

        assertThrows(IllegalArgumentException.class, () -> CorpusPublicKey.ofPem(text));
    }

    /** With only these methods, no caller can write the private half anywhere. */
    @Test
    void noMethodGivesThePrivateKey() {
        Set<String> methods =
                Arrays.stream(CorpusSigningKey.class.getDeclaredMethods())
                        .filter(method -> Modifier.isPublic(method.getModifiers()))
                        .map(Method::getName)
                        .collect(Collectors.toSet());
        CorpusSigningKey key = CorpusSamples.newKey();

        assertEquals(Set.of("ofPem", "sign", "publicKey", "toString"), methods);
        assertEquals("CorpusSigningKey[" + key.publicKey().id() + "]", key.toString());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 63, 65})
    void aSignatureOfAnotherSizeIsWrongAndNoFault(int size) {
        CorpusPublicKey key = CorpusSamples.publicKey();

        assertFalse(key.hasSigned(CorpusSamples.VERSION, new byte[size]));
    }
}
