package docvault.service.corpus.dao;

import static docvault.service.corpus.dao.CorpusRows.EDITOR;
import static docvault.service.corpus.dao.CorpusRows.SIGNATURE;
import static docvault.service.corpus.dao.CorpusRows.addSource;
import static docvault.service.corpus.dao.CorpusRows.addVersion;
import static docvault.service.corpus.dao.CorpusRows.bytes;
import static docvault.service.corpus.dao.CorpusRows.validFrom;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.corpus.CorpusAction;
import docvault.service.corpus.CorpusEvent;
import docvault.service.corpus.CorpusRelease;
import docvault.service.corpus.CorpusReleaseId;
import docvault.service.corpus.Source;
import docvault.service.corpus.SourceId;
import docvault.service.corpus.SourceVersionId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The tables of the corpus without corpus.source_version. */
@Covers({"FR-50", "FR-51", "FR-52"})
class CorpusDaoTest {

    private static final SourceDao SOURCES = new SourceDao();
    private static final CorpusReleaseDao RELEASES = new CorpusReleaseDao();
    private static final CorpusEventDao EVENTS = new CorpusEventDao();

    private static CorpusRows rows;

    @BeforeAll
    static void connect() {
        rows = new CorpusRows();
    }

    @AfterAll
    static void close() {
        rows.close();
    }

    @Test
    void aSourceIsFoundAgain() {
        rows.rolledBack(tx -> {
            Source source = addSource(tx);
            Source other = addSource(tx);

            assertEquals(Optional.of(source), SOURCES.one(tx, source.id()));
            assertTrue(SOURCES.all(tx).containsAll(List.of(source, other)));
            assertEquals(Optional.empty(), SOURCES.one(tx, new SourceId(UUID.randomUUID())));
        });
    }

    /** The first ID is the biggest as an unsigned number, and the smallest as a signed one. */
    @Test
    void aReleaseHoldsItsVersionsInTheOrderOfTheSignature() {
        SourceVersionId big = new SourceVersionId(new UUID(-1, 0));
        SourceVersionId small = new SourceVersionId(new UUID(1, 0));
        CorpusReleaseId id = new CorpusReleaseId(UUID.randomUUID());
        CorpusReleaseId empty = new CorpusReleaseId(UUID.randomUUID());
        UUID bundle = UUID.randomUUID();
        rows.rolledBack(tx -> {
            RELEASES.add(tx, id, 1000, List.of(big, small), bundle, bytes(32, 5), SIGNATURE);
            RELEASES.add(tx, empty, 1001, List.of(), bundle, bytes(32, 5), SIGNATURE);

            CorpusRelease found = RELEASES.one(tx, id).orElseThrow();
            assertEquals(1000, found.number());
            assertEquals(List.of(small, big), found.versionIds());
            assertEquals(bundle, found.bundleObject());
            assertArrayEquals(bytes(32, 5), found.bundleSha256());
            assertArrayEquals(SIGNATURE, found.signature());
            CorpusRelease newest = RELEASES.newest(tx).orElseThrow();
            assertEquals(empty, newest.id());
            assertEquals(List.of(), newest.versionIds());
        });
    }

    @Test
    void anEventNamesTheUserOfTheTransaction() {
        CorpusReleaseId release = new CorpusReleaseId(UUID.randomUUID());
        rows.rolledBack(tx -> {
            SourceId source = addSource(tx).id();
            SourceVersionId version = addVersion(tx, source, validFrom(1970));
            RELEASES.add(
                    tx,
                    release,
                    1000,
                    List.of(version),
                    UUID.randomUUID(),
                    bytes(32, 5),
                    SIGNATURE);

            EVENTS.add(tx, CorpusAction.SOURCE_ADDED, source, Optional.empty(), Optional.empty());
            EVENTS.add(
                    tx, CorpusAction.APPROVED, source, Optional.of(version), Optional.of(release));

            List<CorpusEvent> events = EVENTS.ofSource(tx, source);
            assertEquals(
                    List.of(CorpusAction.APPROVED, CorpusAction.SOURCE_ADDED),
                    events.stream().map(CorpusEvent::action).toList());
            assertEquals(EDITOR, events.getFirst().editorSub());
            assertEquals(source, events.getFirst().sourceId());
            assertEquals(Optional.of(version), events.getFirst().versionId());
            assertEquals(Optional.of(release), events.getFirst().releaseId());
            assertEquals(Optional.empty(), events.getLast().versionId());
            assertEquals(Optional.empty(), events.getLast().releaseId());
        });
    }

    /** The database accepts each action that Java knows. */
    @Test
    void theDatabaseKnowsEachAction() {
        rows.rolledBack(tx -> {
            SourceId source = addSource(tx).id();
            for (CorpusAction action : CorpusAction.values()) {
                EVENTS.add(tx, action, source, Optional.empty(), Optional.empty());
            }
            assertEquals(CorpusAction.values().length, EVENTS.ofSource(tx, source).size());
        });
    }
}
