package docvault.service.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.log.LogLines;
import io.vertx.core.json.JsonObject;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** What the command shows, and when it writes. FirstStartTest starts it as a real command. */
@Covers("NFR-55")
class MarkStorageTest {

    private static final UUID OTHER = UUID.randomUUID();

    private final MemoryInstallation installation = new MemoryInstallation();
    private final MemoryBucket vault = new MemoryBucket(BucketRole.VAULT);
    private final MemoryBucket control = new MemoryBucket(BucketRole.CONTROL);

    private int exitCode;

    @Test
    void withoutTheWordItOnlyLooks() {
        vault.isUnused = false;
        control.hold(OTHER, BucketRole.CONTROL);

        List<JsonObject> lines = run();

        assertEquals(0, exitCode);
        assertEquals(2, lines.size());
        assertLine(lines.getFirst(), "vault missing 1", null);
        assertLine(lines.getLast(), "control foreign 0", OTHER.toString());
        assertEquals(0, vault.writes + control.writes);
        assertFalse(installation.isMarked);
    }

    /** After a restore: the objects are back, and the old marker is not. */
    @Test
    void itMarksABucketWithFiles() {
        vault.isUnused = false;

        List<JsonObject> lines = run("--real");

        assertEquals(0, exitCode);
        assertEquals("storage_marked", lines.getLast().getString("event"));
        assertEquals(2, lines.getLast().getInteger("count"));
        assertTrue(vault.isMarkerOf(installation.id) && control.isMarkerOf(installation.id));
        assertTrue(installation.isMarked);
        assertTrue(installation.isStopped, "the database is empty, and the bucket is not");

        run("--real");
        assertEquals(2, vault.writes + control.writes, "a good marker stays");
    }

    @Test
    void anotherInstallationNeedsItsId() {
        vault.hold(OTHER, BucketRole.VAULT);

        assertRefused("wrong_bucket", "--real");
        assertRefused("wrong_bucket", "--real", "--replace", UUID.randomUUID().toString());

        run("--real", "--replace", OTHER.toString());
        assertEquals(0, exitCode);
        assertTrue(vault.isMarkerOf(installation.id) && control.isMarkerOf(installation.id));
        assertTrue(installation.isMarked);
    }

    @Test
    void twoNamesThatChangedPlacesAreRefused() {
        vault.hold(installation.id, BucketRole.CONTROL);
        control.hold(installation.id, BucketRole.VAULT);

        assertRefused("wrong_bucket", "--real");
        List<JsonObject> lines =
                assertRefused("wrong_bucket", "--real", "--replace", installation.id.toString());

        assertEquals("control", lines.getFirst().getString("markerBucket"));
        assertEquals("vault", lines.get(1).getString("markerBucket"));
    }

    /** Two buckets without a marker changed places. Only their files show it. */
    @ParameterizedTest
    @CsvSource({
        "VAULT, DELETE_LIST",
        "VAULT, BACKUP_NOTE",
        "CONTROL, LOCKED_FILE",
        "VAULT, CORPUS_FILE",
        "CONTROL, CORPUS_TEXT",
        "VAULT, CORPUS_RELEASE",
        "CONTROL, BACKUP_COPY",
        "VAULT, BACKUP_DUMP",
        "CONTROL, BACKUP_REMOVED"
    })
    void aFileOfAnotherBucketStopsBoth(BucketRole role, FileSign sign) {
        (role == BucketRole.VAULT ? vault : control).files.add(sign);

        int place = role == BucketRole.VAULT ? 0 : 1;
        JsonObject line = assertRefused("other_files", "--real").get(place);
        assertEquals(role.toString(), line.getString("bucket"));
        assertEquals(sign.toString(), line.getString("otherFiles"));

        assertEquals(sign.toString(), run().get(place).getString("otherFiles"));
        assertEquals(0, exitCode, "without --real it only looks");
    }

    /** No word that permits a marker also permits the files. */
    @Test
    void aFileOfAnotherBucketStopsAlsoAReplacement() {
        vault.files.add(FileSign.DELETE_LIST);

        vault.hold(OTHER, BucketRole.VAULT);
        assertRefused("other_files", "--real", "--replace", OTHER.toString());

        vault.holdText("TEST-text");
        assertRefused("other_files", "--real", "--replace", "unreadable");
    }

    @Test
    void theOwnFilesOfABucketStopNothing() {
        vault.files.add(FileSign.LOCKED_FILE);
        control.files.addAll(Set.of(FileSign.DELETE_LIST, FileSign.BACKUP_NOTE));

        run("--real");

        assertEquals(0, exitCode);
        assertTrue(installation.isMarked);
    }

    /** After a restore the ID is a new one, and the old live buckets can change places too. */
    @Test
    void namesOfAnotherInstallationThatChangedPlacesAreRefused() {
        vault.hold(OTHER, BucketRole.CONTROL);
        control.hold(OTHER, BucketRole.VAULT);

        assertRefused("wrong_bucket", "--real", "--replace", OTHER.toString());
    }

    /** It can be the marker of a live bucket. */
    @Test
    void aMarkerThatNobodyCanReadNeedsItsWord() {
        control.holdText("TEST-text");

        assertRefused("wrong_bucket", "--real");
        assertRefused("wrong_bucket", "--real", "--replace", installation.id.toString());

        run("--real", "--replace", "unreadable");
        assertEquals(0, exitCode);
        assertTrue(vault.isMarkerOf(installation.id) && control.isMarkerOf(installation.id));
    }

    @Test
    void twoForeignMarkersAreRefused() {
        vault.hold(OTHER, BucketRole.VAULT);
        control.hold(UUID.randomUUID(), BucketRole.CONTROL);

        assertRefused("wrong_bucket", "--real", "--replace", OTHER.toString());
        assertRefused("wrong_bucket", "--real", "--replace", "unreadable");
    }

    @Test
    void aFaultOfS3HasItsName() {
        control.fault = Optional.of(StoreFault.ACCESS_DENIED);

        List<JsonObject> lines = run("--real");

        assertEquals(1, exitCode);
        assertEquals("access_denied", lines.getLast().getString("failureCode"));
        assertEquals(0, vault.writes);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "TEST-word",
                "--replace 00000000-0000-4000-8000-000000000000",
                "--real --replace",
                "--real --replace 1-1-1-1-1",
                "--real --replace foreign",
                "--real --real"
            })
    void aWordThatNobodyKnowsIsRefused(String words) {
        List<JsonObject> lines =
                LogLines.of(
                        () -> exitCode = MarkStorage.run(Map.of(), List.of(words.split(" ", -1))));

        assertEquals(1, exitCode);
        assertEquals("command_not_valid", lines.getLast().getString("failureCode"));
    }

    @Test
    void withoutTheLoginOfTheDatabaseItEnds() {
        List<JsonObject> lines = LogLines.of(() -> exitCode = MarkStorage.run(Map.of(), List.of()));

        assertEquals(1, exitCode);
        assertEquals("database_config_not_valid", lines.getLast().getString("failureCode"));
    }

    private List<JsonObject> assertRefused(String code, String... words) {
        int writes = vault.writes + control.writes;

        List<JsonObject> lines = run(words);

        assertEquals(1, exitCode);
        assertEquals("storage_mark_failed", lines.getLast().getString("event"));
        assertEquals(code, lines.getLast().getString("failureCode"));
        assertEquals(writes, vault.writes + control.writes);
        assertFalse(installation.isMarked);
        return lines;
    }

    private List<JsonObject> run(String... words) {
        MarkWish wish = MarkWish.parse(List.of(words)).orElseThrow();
        return LogLines.of(
                () -> exitCode = MarkStorage.run(installation, List.of(vault, control), wish));
    }

    private void assertLine(JsonObject line, String expected, String markerId) {
        assertEquals("storage_marker_seen", line.getString("event"));
        assertEquals(installation.id.toString(), line.getString("installationId"));
        assertEquals(markerId, line.getString("markerId"));
        assertEquals(
                expected,
                line.getString("bucket")
                        + " "
                        + line.getString("marker")
                        + " "
                        + line.getInteger("count"));
    }
}
