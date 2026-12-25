package docvault.service.corpus.dao;

import static docvault.service.corpus.dao.CorpusRows.DAY;
import static docvault.service.corpus.dao.CorpusRows.FILE;
import static docvault.service.corpus.dao.CorpusRows.SIGNATURE;
import static docvault.service.corpus.dao.CorpusRows.TEXT;
import static docvault.service.corpus.dao.CorpusRows.addApproved;
import static docvault.service.corpus.dao.CorpusRows.addReady;
import static docvault.service.corpus.dao.CorpusRows.addSource;
import static docvault.service.corpus.dao.CorpusRows.addVersion;
import static docvault.service.corpus.dao.CorpusRows.bytes;
import static docvault.service.corpus.dao.CorpusRows.validFrom;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.corpus.OfficialFile;
import docvault.service.corpus.OfficialText;
import docvault.service.corpus.SourceId;
import docvault.service.corpus.SourceVersion;
import docvault.service.corpus.SourceVersionId;
import docvault.service.corpus.SourceVersionState;
import docvault.service.corpus.Validity;
import docvault.service.db.Tx;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The table corpus.source_version: the numbers, the files and the states. */
@Covers({"FR-50", "FR-51", "FR-52"})
class SourceVersionDaoTest {

    private static final SourceVersionDao VERSIONS = new SourceVersionDao();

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
    void eachNewVersionIsADraftWithTheNextNumberOfItsSource() {
        Validity all =
                new Validity(
                        1970,
                        OptionalInt.of(1971),
                        Optional.of(DAY),
                        Optional.of(DAY.plusDays(1)),
                        DAY.plusDays(2),
                        Optional.of("TEST-need"));
        rows.rolledBack(tx -> {
            SourceId source = addSource(tx).id();
            SourceVersionId first = addVersion(tx, source, all);
            SourceVersionId second = addVersion(tx, source, validFrom(1970));
            SourceVersionId ofOther = addVersion(tx, addSource(tx).id(), validFrom(1970));

            SourceVersion found = VERSIONS.one(tx, first).orElseThrow();
            assertEquals(source, found.sourceId());
            assertEquals(1, found.number());
            assertEquals(SourceVersionState.DRAFT, found.state());
            assertEquals(all, found.validity());
            assertTrue(found.file().isEmpty());
            assertTrue(found.text().isEmpty());
            assertTrue(found.signature().isEmpty());
            assertTrue(found.approvedAt().isEmpty());
            assertEquals(validFrom(1970), VERSIONS.one(tx, second).orElseThrow().validity());
            assertEquals(1, VERSIONS.one(tx, ofOther).orElseThrow().number());
            assertEquals(
                    List.of(second, first),
                    VERSIONS.ofSource(tx, source).stream().map(SourceVersion::id).toList());
            assertFalse(
                    VERSIONS.add(
                            tx,
                            new SourceVersionId(UUID.randomUUID()),
                            new SourceId(UUID.randomUUID()),
                            validFrom(1970)));
        });
    }

    @Test
    void aTextIsOnlyStoredForItsOwnFile() {
        rows.rolledBack(tx -> {
            SourceVersionId id = addVersion(tx, addSource(tx).id(), validFrom(1970));

            assertFalse(VERSIONS.storeText(tx, id, FILE.sha256(), TEXT));
            assertTrue(VERSIONS.storeFile(tx, id, FILE));
            assertFalse(VERSIONS.storeText(tx, id, bytes(32, 9), TEXT));
            assertTrue(VERSIONS.storeText(tx, id, FILE.sha256(), TEXT));

            SourceVersion found = VERSIONS.one(tx, id).orElseThrow();
            assertSame(FILE, found.file().orElseThrow());
            assertSame(TEXT, found.text().orElseThrow());

            assertTrue(VERSIONS.storeFile(tx, id, FILE));
            assertTrue(VERSIONS.one(tx, id).orElseThrow().text().isEmpty());
        });
    }

    @Test
    void anApprovedVersionReplacesOnlyTheOneOfTheSameYear() {
        rows.rolledBack(tx -> {
            SourceId source = addSource(tx).id();
            SourceVersionId old = addApproved(tx, source, 1970);
            SourceVersionId otherYear = addApproved(tx, source, 1971);
            SourceVersionId next = addReady(tx, source, 1970);

            assertEquals(Optional.of(old), VERSIONS.replace(tx, source, 1970));
            assertEquals(Optional.empty(), VERSIONS.replace(tx, source, 1970));
            assertTrue(VERSIONS.approve(tx, next, SIGNATURE));

            SourceVersion approved = VERSIONS.lock(tx, next).orElseThrow();
            assertEquals(SourceVersionState.APPROVED, approved.state());
            assertArrayEquals(SIGNATURE, approved.signature().orElseThrow());
            assertEquals(approved.createdAt(), approved.approvedAt().orElseThrow());
            assertEquals(SourceVersionState.REPLACED, stateOf(tx, old));
            assertEquals(List.of(next, otherYear), approvedOf(tx, source));
        });
    }

    @Test
    void aVersionChangesOnlyFromTheRightState() {
        rows.rolledBack(tx -> {
            SourceId source = addSource(tx).id();
            SourceVersionId draft = addReady(tx, source, 1970);
            assertFalse(VERSIONS.withdraw(tx, draft));

            SourceVersionId approved = addApproved(tx, source, 1971);
            assertFalse(VERSIONS.approve(tx, approved, SIGNATURE));
            assertFalse(VERSIONS.storeFile(tx, approved, FILE));
            assertFalse(VERSIONS.storeText(tx, approved, FILE.sha256(), TEXT));
            assertTrue(VERSIONS.withdraw(tx, approved));
            assertFalse(VERSIONS.withdraw(tx, approved));
            assertFalse(VERSIONS.approve(tx, approved, SIGNATURE));

            SourceVersionId replaced = addApproved(tx, source, 1972);
            VERSIONS.replace(tx, source, 1972);
            assertTrue(VERSIONS.withdraw(tx, replaced));

            assertEquals(SourceVersionState.WITHDRAWN, stateOf(tx, replaced));
            assertEquals(List.of(), approvedOf(tx, source));
        });
    }

    private static SourceVersionState stateOf(Tx tx, SourceVersionId id) {
        return VERSIONS.one(tx, id).orElseThrow().state();
    }

    private static List<SourceVersionId> approvedOf(Tx tx, SourceId source) {
        return VERSIONS.approved(tx).stream()
                .filter(version -> version.sourceId().equals(source))
                .map(SourceVersion::id)
                .toList();
    }

    private static void assertSame(OfficialFile expected, OfficialFile found) {
        assertEquals(expected.mediaType(), found.mediaType());
        assertEquals(expected.bytes(), found.bytes());
        assertArrayEquals(expected.sha256(), found.sha256());
        assertEquals(expected.object(), found.object());
    }

    private static void assertSame(OfficialText expected, OfficialText found) {
        assertArrayEquals(expected.sha256(), found.sha256());
        assertEquals(expected.pageCount(), found.pageCount());
        assertEquals(expected.object(), found.object());
    }
}
