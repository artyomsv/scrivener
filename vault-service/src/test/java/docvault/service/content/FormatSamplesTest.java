package docvault.service.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.crypto.ContentPart;
import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.NotOpened;
import docvault.crypto.OpeningInput;
import docvault.crypto.PaddingFrame;
import docvault.crypto.StreamNotOpened;
import docvault.crypto.Suite1;
import docvault.service.content.TestContents.Case;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * T-CRY-06: the stored sample of each format version opens and gives its content, and the writer
 * writes only the newest version.
 */
@Covers("NFR-56")
class FormatSamplesTest {

    private static final Path SAMPLES = Path.of("../testdata/formats");

    /** A file in S3 is a stream, and it has no class for its content. */
    private static final String STORED_FILE = "stored_object";

    private final Suite1 suite = new Suite1();

    static List<Case<?>> cases() {
        return TestContents.all();
    }

    /** Also the other way round: a sample without a format is found. */
    @Test
    void eachVersionOfEachTypeHasASample() throws IOException {
        Set<String> expected = new TreeSet<>(Set.of(STORED_FILE + "/v1.bin"));
        for (Case<?> entry : cases()) {
            for (int version = 1; version <= entry.format().newest(); version++) {
                expected.add(entry.format().recordType() + "/v" + version + ".bin");
            }
        }

        assertEquals(expected, samples());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void theSampleOpensAndGivesItsContent(Case<?> entry) throws IOException, NotOpened {
        String type = entry.format().recordType();
        for (int version = 1; version <= entry.format().newest(); version++) {
            byte[] envelope = Files.readAllBytes(SAMPLES.resolve(type + "/v" + version + ".bin"));

            assertEquals(version, envelope[0]);
            assertEquals(
                    entry.content(),
                    entry.read(version, open(envelope, type, entry.format().part())));
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void aChangedSampleOrAnotherTypeDoesNotOpen(Case<?> entry) throws IOException {
        String type = entry.format().recordType();
        ContentPart part = entry.format().part();
        byte[] envelope = Files.readAllBytes(SAMPLES.resolve(type + "/v1.bin"));

        assertThrows(NotOpened.class, () -> open(envelope, "TEST-type", part));
        envelope[envelope.length - 1]++;
        assertThrows(NotOpened.class, () -> open(envelope, type, part));
    }

    @Test
    void theSampleOfAStoredFileOpensAsAStream() throws IOException, NotOpened {
        byte[] envelope = Files.readAllBytes(SAMPLES.resolve(STORED_FILE + "/v1.bin"));

        assertEquals(1, envelope[0]);
        assertEquals("TEST-content of a stored file", openFile(envelope));

        envelope[envelope.length - 1]++;
        assertThrows(StreamNotOpened.class, () -> openFile(envelope));
    }

    private String openFile(byte[] envelope) throws IOException, NotOpened {
        try (KeyBytes key = key();
                OpeningInput frame =
                        suite.openStream(
                                key,
                                new ByteArrayInputStream(envelope),
                                context(STORED_FILE, ContentPart.CONTENT));
                InputStream content = PaddingFrame.unwrap(frame, 256)) {
            return new String(content.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void theWriterWritesTheNewestVersion(Case<?> entry) throws IOException, NotOpened {
        String type = entry.format().recordType();
        ContentPart part = entry.format().part();
        try (KeyBytes key = key()) {
            byte[] envelope = suite.lock(key, entry.write(), context(type, part));

            assertEquals(entry.format().newest(), envelope[0]);
            assertEquals(entry.content(), entry.read(envelope[0], open(envelope, type, part)));
        }
    }

    private byte[] open(byte[] envelope, String type, ContentPart part)
            throws IOException, NotOpened {
        try (KeyBytes key = key()) {
            return suite.open(key, envelope, context(type, part));
        }
    }

    /** All samples have these IDs (testdata/formats/README.md). */
    private static LockContext context(String type, ContentPart part) {
        return new LockContext.Content(TestContents.id(1), type, TestContents.id(3), part, 1);
    }

    private static KeyBytes key() throws IOException {
        String text = Files.readString(SAMPLES.resolve("TEST-data-key.hex")).strip();
        return KeyBytes.copyOf(HexFormat.of().parseHex(text));
    }

    private static Set<String> samples() throws IOException {
        try (Stream<Path> files = Files.walk(SAMPLES)) {
            return files.filter(file -> file.toString().endsWith(".bin"))
                    .map(file -> SAMPLES.relativize(file).toString().replace('\\', '/'))
                    .collect(Collectors.toCollection(TreeSet::new));
        }
    }
}
