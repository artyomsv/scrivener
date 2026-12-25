package docvault.service.corpus;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.corpus.BundleRefusedException.Reason;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** The compressed file of a bundle: its bytes, its limits and its reader. */
@Covers({"FR-51", "FR-61"})
class BundleFileTest {

    /** job-contract tests this file against the schema. */
    private static final Path SAMPLE =
            Path.of("../job-contract/src/test/resources/samples/corpus-bundle-good.json");

    private static final ReleaseBundle BUNDLE =
            ReleaseBundle.of(List.of(BundleRows.full(), BundleRows.small()));

    @Test
    void theSameVersionsGiveTheSameBytes() {
        byte[] file = BundleFile.FORM.write(BUNDLE);
        ReleaseBundle later =
                ReleaseBundle.of(
                        List.of(
                                BundleRows.ofAnotherDay(BundleRows.small()),
                                BundleRows.ofAnotherDay(BundleRows.full())));

        assertArrayEquals(file, BundleFile.FORM.write(later));
        ReleaseBundle other = ReleaseBundle.of(List.of(BundleRows.full()));
        assertFalse(Arrays.equals(file, BundleFile.FORM.write(other)), "the control");
    }

    /** Bytes 3 to 7 are the flags and the time. A name would need a flag. */
    @Test
    void theHeadHasNoTimeAndNoName() {
        byte[] file = BundleFile.FORM.write(BUNDLE);

        assertArrayEquals(new byte[5], Arrays.copyOfRange(file, 3, 8));
    }

    /** Also the order of the fields. The sample has spaces and line ends, the bundle has none. */
    @Test
    void theTextIsTheSampleOfTheSchema() throws IOException {
        String sample = Files.readString(SAMPLE).replaceAll("\n *", "");

        String text = unpacked(BundleFile.FORM.write(BUNDLE));

        assertEquals(sample.replace("\": ", "\":").replace(", \"", ",\""), text);
    }

    @Test
    void theReaderGivesBackAllFieldsAndPassages() {
        assertEquals(BUNDLE, read(BundleFile.FORM.write(BUNDLE)));
        ReleaseBundle empty = ReleaseBundle.of(List.of());
        assertEquals(empty, read(BundleFile.FORM.write(empty)));
    }

    @Test
    void theWriterStopsAtEachLimit() throws IOException {
        byte[] file = BundleFile.FORM.write(BUNDLE);
        int textBytes = unpacked(file).getBytes(StandardCharsets.UTF_8).length;

        assertArrayEquals(file, new BundleFile(file.length, textBytes).write(BUNDLE));
        assertRefused(
                Reason.TOO_LARGE, () -> new BundleFile(file.length - 1, textBytes).write(BUNDLE));
        assertRefused(
                Reason.TOO_LARGE, () -> new BundleFile(file.length, textBytes - 1).write(BUNDLE));
    }

    @Test
    void theReaderStopsAtTheLimitOfTheText() throws IOException {
        byte[] file = BundleFile.FORM.write(BUNDLE);
        int textBytes = unpacked(file).getBytes(StandardCharsets.UTF_8).length;
        byte[] hash = BundleFile.sha256(file);

        assertEquals(BUNDLE, new BundleFile(file.length, textBytes).read(file, hash));
        assertRefused(
                Reason.TOO_LARGE,
                () -> new BundleFile(file.length, textBytes - 1).read(file, hash));
    }

    /** One byte more than the limit, in a file of about 150 KB. */
    @Test
    void aSmallFileWithTooMuchTextIsRefused() throws IOException {
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        try (OutputStream text = new GZIPOutputStream(file)) {
            byte[] spaces = new byte[1_000_000];
            Arrays.fill(spaces, (byte) ' ');
            for (int part = 0; part < 150; part++) {
                text.write(spaces);
            }
            text.write(' ');
        }

        assertRefused(Reason.TOO_LARGE, () -> read(file.toByteArray()));
    }

    @Test
    void anotherHashIsRefusedBeforeTheFileIsUnpacked() {
        byte[] file = BundleFile.FORM.write(BUNDLE);
        byte[] hash = BundleFile.sha256(file);
        file[file.length - 1]++;

        assertRefused(Reason.DAMAGED, () -> new BundleFile(file.length, 0).read(file, hash));
    }

    @ParameterizedTest
    @CsvSource({
        "'\"format\":1', '\"format\":2'",
        "'\"format\":1', '\"format\":1,\"format\":1'",
        "'\"format\":1', '\"format\":1,\"TEST\":1'",
        "'\"format\":1,', ''",
        "'\"fileBytes\":1,', ''",
        "'\"title\":\"TEST-title\",', ''",
        "'\"versionId\":\"0', '\"versionId\":\"f'",
        "'\"page\":3', '\"page\":4'",
        "'\"page\":3', '\"page\":0'",
        "'\"text\":\"TEST-end\"', '\"text\":\"\"'",
    })
    void anotherFormIsRefused(String good, String bad) throws IOException {
        String text = unpacked(BundleFile.FORM.write(BUNDLE));
        assertEquals(BUNDLE, read(packed(text)), "the control");
        String changed = text.replace(good, bad);
        assertFalse(text.equals(changed));

        assertRefused(Reason.DAMAGED, () -> read(packed(changed)));
    }

    @ParameterizedTest
    @CsvSource({"''", "null", "{}", "TEST"})
    void aFileWithoutABundleIsRefused(String text) {
        assertRefused(Reason.DAMAGED, () -> read(packed(text)));
        assertRefused(Reason.DAMAGED, () -> read(text.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void moreTextAfterTheBundleIsRefused() throws IOException {
        String text = unpacked(BundleFile.FORM.write(BUNDLE));

        assertRefused(Reason.DAMAGED, () -> read(packed(text + "{}")));
    }

    private static ReleaseBundle read(byte[] file) {
        return BundleFile.FORM.read(file, BundleFile.sha256(file));
    }

    /** A call that can fail with an IOException of the test itself. */
    private interface Call {
        void run() throws IOException;
    }

    private static void assertRefused(Reason reason, Call call) {
        assertEquals(reason, assertThrows(BundleRefusedException.class, () -> call.run()).reason());
    }

    private static byte[] packed(String text) throws IOException {
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        try (OutputStream out = new GZIPOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return file.toByteArray();
    }

    private static String unpacked(byte[] file) throws IOException {
        try (GZIPInputStream text = new GZIPInputStream(new ByteArrayInputStream(file))) {
            return new String(text.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
