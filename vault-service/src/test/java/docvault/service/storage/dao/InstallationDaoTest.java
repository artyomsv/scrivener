package docvault.service.storage.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.db.OwnDatabase;
import docvault.service.storage.GarbageRelease;
import docvault.service.storage.GarbageState;
import docvault.service.storage.ObjectId;
import docvault.service.storage.ObjectKind;
import docvault.service.storage.ObjectName;
import docvault.service.storage.StoredObject;
import docvault.service.vault.dao.TestVaults;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The worker role sees the files of all users. FirstStartTest has the other answer: it starts the
 * service with an empty database of its own.
 */
@Covers("NFR-55")
class InstallationDaoTest {

    /** The one row is for all tests, so the last step ends the stop again. */
    @Test
    void onlyAReleaseEndsAStopOfTheDeletion() {
        InstallationDao dao = new InstallationDao();
        try (TestVaults vaults = new TestVaults()) {
            vaults.asWorker(dao::stopGarbage);
            vaults.asWorker(dao::stopGarbage);
            assertEquals(new GarbageState(true, 0), vaults.asWorker(dao::garbage));

            count(vaults, 5);
            assertEquals(GarbageRelease.HIGHER_THAN_COUNT, release(vaults, 6));
            assertEquals(new GarbageState(true, 0), vaults.asWorker(dao::garbage));
            assertEquals(GarbageRelease.RELEASED, release(vaults, 5));
            assertEquals(new GarbageState(false, 5), vaults.asWorker(dao::garbage));
            assertEquals(GarbageRelease.NOT_STOPPED, release(vaults, 4));
            assertEquals(new GarbageState(false, 5), vaults.asWorker(dao::garbage));

            vaults.asWorker(dao::stopGarbage);
            assertEquals(new GarbageState(true, 0), vaults.asWorker(dao::garbage));
            assertEquals(GarbageRelease.RELEASED, release(vaults, 5));
            assertTrue(lower(vaults, 3));
            assertFalse(lower(vaults, 4), "it never goes up");
            assertEquals(new GarbageState(false, 3), vaults.asWorker(dao::garbage));
            assertTrue(lower(vaults, 0));
            assertEquals(new GarbageState(false, 0), vaults.asWorker(dao::garbage));
        }
    }

    /** Also a backup from before the column gets the stop. */
    @Test
    void onlyANewInstallationWithoutAFileLosesTheFirstStop() throws Exception {
        InstallationDao dao = new InstallationDao();
        try (OwnDatabase database = new OwnDatabase();
                TestVaults vaults = new TestVaults(new OneConnection(database.pools(), 2))) {
            addFile(vaults);
            assertEquals(new GarbageState(true, 0), vaults.asWorker(dao::garbage));
            assertEquals(GarbageRelease.HIGHER_THAN_COUNT, release(vaults, 1), "no count yet");
            mark(vaults, true);
            assertTrue(vaults.asWorker(dao::read).isMarked());
            assertEquals(new GarbageState(true, 0), vaults.asWorker(dao::garbage));
        }
        try (OwnDatabase database = new OwnDatabase();
                TestVaults vaults = new TestVaults(new OneConnection(database.pools(), 2))) {
            mark(vaults, false);
            assertEquals(new GarbageState(true, 0), vaults.asWorker(dao::garbage));

            vaults.asWorker(
                    tx -> tx.update("UPDATE ops.installation SET marked_at = NULL", Binder.NONE));
            mark(vaults, true);
            assertEquals(new GarbageState(false, 0), vaults.asWorker(dao::garbage));

            vaults.asWorker(dao::stopGarbage);
            mark(vaults, true);
            assertEquals(new GarbageState(true, 0), vaults.asWorker(dao::garbage));
        }
    }

    @Test
    void theTimeOfTheLastCountIsKept() {
        InstallationDao dao = new InstallationDao();
        try (TestVaults vaults = new TestVaults()) {
            count(vaults, 0);

            assertFalse(isLate(vaults, Duration.ofDays(3)));
            assertTrue(isLate(vaults, Duration.ZERO));
        }
    }

    @Test
    void aFileOfAnyVaultCounts() {
        try (TestVaults vaults = new TestVaults()) {
            addFile(vaults);

            assertTrue(vaults.asWorker(new InstallationDao()::hasFiles));
        }
    }

    private static void addFile(TestVaults vaults) {
        StoredObject file =
                new StoredObject(
                        new ObjectId(UUID.randomUUID()),
                        ObjectName.random(),
                        ObjectKind.UPLOAD_FILE,
                        UUID.randomUUID(),
                        256,
                        1);
        vaults.with(
                vaults.add(),
                (tx, vault) -> {
                    new StoredObjectDao().add(tx, vault, file);
                    return file;
                });
    }

    private static void mark(TestVaults vaults, boolean isNew) {
        InstallationDao dao = new InstallationDao();
        vaults.asWorker(tx -> isNew ? dao.setMarkedAsNew(tx) : dao.setMarked(tx));
    }

    private static GarbageRelease release(TestVaults vaults, int permitted) {
        return vaults.asWorker(tx -> new InstallationDao().releaseGarbage(tx, permitted));
    }

    private static void count(TestVaults vaults, long withoutRow) {
        boolean isStored =
                vaults.asWorker(tx -> new InstallationDao().setGarbageCounted(tx, withoutRow));
        assertTrue(isStored);
    }

    private static boolean lower(TestVaults vaults, int permitted) {
        return vaults.asWorker(tx -> new InstallationDao().lowerPermission(tx, permitted));
    }

    private static boolean isLate(TestVaults vaults, Duration age) {
        return vaults.asWorker(tx -> new InstallationDao().isGarbageCountLate(tx, age));
    }
}
