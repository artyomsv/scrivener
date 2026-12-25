package docvault.service.corpus.dao;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.corpus.OfficialFile;
import docvault.service.corpus.OfficialText;
import docvault.service.corpus.Source;
import docvault.service.corpus.SourceId;
import docvault.service.corpus.SourceVersionId;
import docvault.service.corpus.Validity;
import docvault.service.db.OneConnection;
import docvault.service.db.Tx;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.Consumer;

/** Rows of the corpus for the tests of its DAOs. */
final class CorpusRows implements AutoCloseable {

    static final String EDITOR = "TEST-corpus-editor";
    static final LocalDate DAY = LocalDate.EPOCH;
    static final OfficialFile FILE =
            new OfficialFile("application/pdf", 1, bytes(32, 1), UUID.randomUUID());
    static final OfficialText TEXT = new OfficialText(bytes(32, 2), 3, UUID.randomUUID());
    static final byte[] SIGNATURE = bytes(64, 4);

    private static final SourceDao SOURCES = new SourceDao();
    private static final SourceVersionDao VERSIONS = new SourceVersionDao();

    private final OneConnection connection = new OneConnection();

    /** Ends each test, so that its transaction changes nothing. */
    private static final class EndOfTest extends RuntimeException {
        private static final long serialVersionUID = 1;
    }

    /** The app may delete nothing in these tables, so a test ends without a commit. */
    void rolledBack(Consumer<Tx> test) {
        assertThrows(
                EndOfTest.class,
                () ->
                        connection.asUser(
                                EDITOR,
                                tx -> {
                                    test.accept(tx);
                                    throw new EndOfTest();
                                }));
    }

    @Override
    public void close() {
        connection.close();
    }

    static Source addSource(Tx tx) {
        Source source =
                new Source(
                        new SourceId(UUID.randomUUID()),
                        "TEST-publisher",
                        "TEST-title",
                        "https://test.invalid/a",
                        "CH-ZH");
        SOURCES.add(tx, source);
        return source;
    }

    static SourceVersionId addVersion(Tx tx, SourceId source, Validity validity) {
        SourceVersionId id = new SourceVersionId(UUID.randomUUID());
        assertTrue(VERSIONS.add(tx, id, source, validity));
        return id;
    }

    /** A DRAFT with its file and its text. */
    static SourceVersionId addReady(Tx tx, SourceId source, int year) {
        SourceVersionId id = addVersion(tx, source, validFrom(year));
        assertTrue(VERSIONS.storeFile(tx, id, FILE));
        assertTrue(VERSIONS.storeText(tx, id, FILE.sha256(), TEXT));
        return id;
    }

    static SourceVersionId addApproved(Tx tx, SourceId source, int year) {
        SourceVersionId id = addReady(tx, source, year);
        assertTrue(VERSIONS.approve(tx, id, SIGNATURE));
        return id;
    }

    static Validity validFrom(int year) {
        return new Validity(
                year,
                OptionalInt.empty(),
                Optional.empty(),
                Optional.empty(),
                DAY,
                Optional.empty());
    }

    static byte[] bytes(int count, int value) {
        byte[] bytes = new byte[count];
        Arrays.fill(bytes, (byte) value);
        return bytes;
    }
}
