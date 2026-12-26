package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.stack.Place.Kind;
import docvault.stack.Report.Hit;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * T-CPY-05: the backup of a stack with an open session holds no row of it, and no dump opens
 * without the offline key. Neither the copied files nor the opened dumps hold a marker. This runs
 * before StackSearchTest, which stops the stack.
 */
@Tag("search")
@Order(1)
@Covers({"NFR-03", "NFR-54"})
class BackupCopyTest {

    private static final String PROJECT = System.getProperty("docvault.stack.project");

    /** An object of the live storage. The app stores only locked ones. */
    private static final Marker OBJECT = Marker.fresh("object");

    /** A normal row of each database. An opened dump must show it. */
    private static final Map<String, Marker> ROWS =
            Map.of(
                    "docvault",
                    Marker.fresh("row-docvault"),
                    "keycloak",
                    Marker.fresh("row-keycloak"));

    private static final Marker SESSION = Marker.fresh("session");

    /** Leaves out the option that keeps the session rows away. */
    private static final String PLANTED_PG_DUMP =
            """
            #!/bin/sh
            for word; do
              shift
              [ "$word" = --no-unlogged-table-data ] || set -- "$@" "$word"
            done
            exec /usr/bin/pg_dump "$@"
            """;

    private static final List<Marker> SECRET = new ArrayList<>(List.of(SESSION));

    @TempDir static Path folder;

    private static Backup backup;

    private static String good;

    private static String planted;

    @BeforeAll
    static void makeBothBackups() throws Exception {
        SECRET.addAll(Stranger.sendMarkers());
        backup = new Backup(PROJECT, folder);
        backup.put("vault/o/TEST-control", OBJECT.text());
        for (String database : Backup.DATABASES) {
            String row = ROWS.get(database).text();
            backup.sql(database, "CREATE TABLE test_row AS SELECT '" + row + "' AS name");
        }
        backup.sql("docvault", openSession(SESSION.text()));
        good = backup.run();
        planted = backup.runWithPgDump(PLANTED_PG_DUMP);
        backup.takeCopy();
    }

    @Test
    void theCopiedFilesHoldNoMarker() throws IOException {
        assertEquals(Report.CLEAN, searchFiles(backup.files()));
    }

    /** The search also opens the packed rows, so it would see a dump without a lock. */
    @Test
    void aDumpWithoutALockIsFound() throws IOException {
        List<Place> files = new ArrayList<>(backup.files());
        files.add(
                new Place(Kind.BACKUP, "TEST-unlocked", () -> backup.opened(planted, "docvault")));

        Report report = searchFiles(files);

        assertEquals(Set.of(), report.faults());
        assertEquals(Set.of("TEST-unlocked row-docvault", "TEST-unlocked session"), found(report));
    }

    @Test
    void theOpenedDumpsHoldNoMarkerAndNoSession() {
        for (String database : Backup.DATABASES) {
            assertEquals(Report.CLEAN, searchDump(good, database), database);
        }
    }

    @Test
    void aSessionInADumpIsFound() {
        Report report = searchDump(planted, "docvault");

        assertEquals(Set.of(), report.faults());
        assertEquals(Set.of(Backup.dump(planted, "docvault") + " session"), found(report));
    }

    @Test
    void onlyTheOfflineKeyOpensTheDumps() throws IOException {
        List<String> all = new ArrayList<>();
        for (String run : List.of(good, planted)) {
            for (String database : Backup.DATABASES) {
                all.add("/offline/key " + run + "/" + database + ".dump.age");
                assertEquals(List.of("X25519"), backup.receivers(run, database));
            }
        }

        assertEquals(List.of(), backup.openings(false));
        assertEquals(all.stream().sorted().toList(), backup.openings(true));
    }

    /** One session, as the service writes it. The vault is of the same made-up person. */
    private static String openSession(String marker) {
        return """
        INSERT INTO vault.app_user (sub, log_user_id) VALUES ('TEST-backup', gen_random_uuid());
        INSERT INTO vault.vault (id, owner_sub) VALUES (gen_random_uuid(), 'TEST-backup');
        INSERT INTO session.vault_session (lookup_id, id, sub, sid, vault_id, epoch, device_type,
            locked_vault_key, idle_ends_at, total_ends_at)
          SELECT sha256('TEST-session'), gen_random_uuid(), owner_sub, '%1$s', id, epoch, 'DESKTOP',
              convert_to('%1$s', 'UTF8'), now() + interval '1 hour', now() + interval '1 hour'
            FROM vault.vault WHERE owner_sub = 'TEST-backup';
        """
                .formatted(marker);
    }

    private static Report searchFiles(List<Place> files) {
        List<Marker> markers = new ArrayList<>(SECRET);
        markers.addAll(ROWS.values());
        return new MarkerSearch(Map.of(Kind.BACKUP, OBJECT)).search(files, markers);
    }

    /** The normal row is the control marker, so an empty dump is a fault. */
    private static Report searchDump(String run, String database) {
        Place dump =
                new Place(
                        Kind.DUMP,
                        Backup.dump(run, database),
                        () -> backup.openedAsSql(run, database));
        return new MarkerSearch(Map.of(Kind.DUMP, ROWS.get(database)))
                .search(List.of(dump), SECRET);
    }

    private static Set<String> found(Report report) {
        return report.hits().stream()
                .map((Hit hit) -> hit.place() + " " + hit.marker())
                .collect(Collectors.toSet());
    }
}
