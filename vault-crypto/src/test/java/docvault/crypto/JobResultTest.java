package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** The two keys of the answer of a job, and what they lock (part 01, section 18). */
@Covers("NFR-06")
class JobResultTest {

    private static final LockContext.Result RESULT =
            new LockContext.Result(Vectors.VAULT, Vectors.JOB, 1, "SCAN", 0);

    private static final LockContext.Result OUTPUT =
            new LockContext.Result(Vectors.VAULT, Vectors.JOB, 1, "OCR", 1);

    private final Suite1 suite = new Suite1();

    @Test
    void theTwoKeysOfTheSpecification() {
        try (KeyBytes secret = secret();
                KeyBytes resultKey = suite.resultKey(secret, Vectors.JOB, 1);
                KeyBytes outputKey = suite.outputKey(secret, Vectors.JOB, 1)) {
            assertArrayEquals(Vectors.value("V9a", "output"), resultKey.copy());
            assertArrayEquals(Vectors.value("V9b", "output"), outputKey.copy());
        }
    }

    @Test
    void anotherAttemptJobOrSecretGivesOtherKeys() {
        try (KeyBytes secret = secret();
                KeyBytes otherSecret = KeyBytes.random()) {
            List<byte[]> keys =
                    Stream.of(
                                    keys(secret, Vectors.JOB, 1),
                                    keys(secret, Vectors.JOB, 2),
                                    keys(secret, Vectors.RECORD, 1),
                                    keys(otherSecret, Vectors.JOB, 1))
                            .flatMap(List::stream)
                            .toList();

            assertEquals(8, keys.stream().map(Vectors.HEX::formatHex).distinct().count());
        }
    }

    private List<byte[]> keys(KeyBytes secret, UUID jobId, int attempt) {
        try (KeyBytes resultKey = suite.resultKey(secret, jobId, attempt);
                KeyBytes outputKey = suite.outputKey(secret, jobId, attempt)) {
            return List.of(resultKey.copy(), outputKey.copy());
        }
    }

    @Test
    void opensTheResultOfTheSpecification() throws NotOpened {
        try (KeyBytes secret = secret();
                KeyBytes key = suite.resultKey(secret, Vectors.JOB, 1)) {
            assertArrayEquals(
                    Vectors.value("V14", "output"),
                    suite.open(key, Vectors.value("V14", "envelope"), RESULT));
        }
    }

    static Stream<LockContext> otherResults() {
        return Stream.of(
                new LockContext.Result(Vectors.RECORD, Vectors.JOB, 1, "SCAN", 0),
                new LockContext.Result(Vectors.VAULT, Vectors.RECORD, 1, "SCAN", 0),
                new LockContext.Result(Vectors.VAULT, Vectors.JOB, 2, "SCAN", 0),
                new LockContext.Result(Vectors.VAULT, Vectors.JOB, 1, "OCR", 0),
                new LockContext.Result(Vectors.VAULT, Vectors.JOB, 1, "SCAN", 1));
    }

    @ParameterizedTest
    @MethodSource("otherResults")
    void aResultWithAnotherFieldIsNotOpened(LockContext context) {
        try (KeyBytes key = KeyBytes.copyOf(Vectors.value("V14", "input"))) {
            assertThrows(
                    NotOpened.class,
                    () -> suite.open(key, Vectors.value("V14", "envelope"), context));
        }
    }

    @Test
    void aResultDoesNotOpenWithTheKeyOfTheNextAttempt() {
        try (KeyBytes secret = secret();
                KeyBytes next = suite.resultKey(secret, Vectors.JOB, 2)) {
            assertThrows(
                    NotOpened.class,
                    () -> suite.open(next, Vectors.value("V14", "envelope"), RESULT));
        }
    }

    @Test
    void opensTheOutputOfTheSpecification() throws NotOpened, IOException {
        try (KeyBytes secret = secret();
                KeyBytes key = suite.outputKey(secret, Vectors.JOB, 1);
                OpeningInput stream = openOutput(key, Vectors.value("V15", "envelope"), OUTPUT)) {
            assertArrayEquals(Vectors.value("V15", "output"), stream.readAllBytes());
            assertTrue(stream.isComplete());
        }
    }

    /** The fields come from the code, as in T-CRY-04. That test locks only small values. */
    @Test
    void eachFieldOfAnOutputIsBound() throws IOException {
        byte[] content = Streams.content(100);
        LockContext context = (LockContext) ContextFields.sample(LockContext.Result.class);
        ByteArrayOutputStream target = new ByteArrayOutputStream();
        try (KeyBytes key = KeyBytes.random()) {
            try (LockingOutput stream = suite.lockStream(key, target, context)) {
                stream.write(content);
                stream.finish();
            }
            byte[] envelope = target.toByteArray();

            assertEquals(
                    List.of(),
                    ContextFields.unbound(
                            LockContext.Result.class,
                            other -> opens(key, envelope, (LockContext) other, content)));
        }
    }

    /** Two outputs of one attempt have one key, so only the number holds them apart. */
    @Test
    void anOutputDoesNotOpenAsAnotherOneOrInAnotherAttempt() {
        byte[] envelope = Vectors.value("V15", "envelope");
        byte[] content = Vectors.value("V15", "output");
        LockContext second = new LockContext.Result(Vectors.VAULT, Vectors.JOB, 1, "OCR", 2);
        try (KeyBytes secret = secret();
                KeyBytes key = suite.outputKey(secret, Vectors.JOB, 1);
                KeyBytes next = suite.outputKey(secret, Vectors.JOB, 2);
                KeyBytes resultKey = suite.resultKey(secret, Vectors.JOB, 1)) {
            assertTrue(opens(key, envelope, OUTPUT, content));
            assertFalse(opens(key, envelope, second, content));
            assertFalse(opens(next, envelope, OUTPUT, content));
            assertFalse(opens(resultKey, envelope, OUTPUT, content));
        }
    }

    @Test
    void aNegativeAttemptOrNumberIsRefused() {
        LockContext negative = new LockContext.Result(Vectors.VAULT, Vectors.JOB, 1, "OCR", -1);
        try (KeyBytes secret = secret()) {
            assertThrows(
                    IllegalArgumentException.class, () -> suite.resultKey(secret, Vectors.JOB, -1));
            assertThrows(
                    IllegalArgumentException.class, () -> suite.outputKey(secret, Vectors.JOB, -1));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> suite.lock(secret, new byte[1], negative));
        }
    }

    @Test
    void theTextOfTheKeysShowsNoKey() {
        try (KeyBytes secret = secret();
                KeyBytes resultKey = suite.resultKey(secret, Vectors.JOB, 1);
                KeyBytes outputKey = suite.outputKey(secret, Vectors.JOB, 1)) {
            assertEquals("KeyBytes[32]", resultKey.toString());
            assertEquals("KeyBytes[32]", outputKey.toString());
        }
    }

    private boolean opens(KeyBytes key, byte[] envelope, LockContext context, byte[] content) {
        try (OpeningInput stream = openOutput(key, envelope, context)) {
            return Arrays.equals(content, stream.readAllBytes()) && stream.isComplete();
        } catch (NotOpened | StreamNotOpened e) {
            return false;
        } catch (IOException e) {
            throw new IllegalStateException("The source had a fault", e);
        }
    }

    private OpeningInput openOutput(KeyBytes key, byte[] envelope, LockContext context)
            throws NotOpened, IOException {
        return suite.openStream(key, new ByteArrayInputStream(envelope), context);
    }

    private static KeyBytes secret() {
        return KeyBytes.copyOf(Vectors.value("V9a", "input"));
    }
}
