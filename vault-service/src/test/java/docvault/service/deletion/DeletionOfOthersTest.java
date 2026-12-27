package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.deletion.dao.TaskRow;
import docvault.service.document.TestUploads;
import docvault.service.document.TestUploads.Rows;
import docvault.service.vault.VaultId;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.Refusal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** T-ISO-06 for deletions: nothing of user A goes, whatever the task of user B says. */
@Covers("NFR-12")
class DeletionOfOthersTest {

    private final TestDeletions test = new TestDeletions();
    private final String a = test.users.add();
    private final String b = test.users.add();
    private final Rows ofA = test.upload(a, 1);

    @AfterEach
    void close() {
        test.close();
    }

    @Test
    void theIdsOfAnotherUserFindNothing() {
        test.plan(b, DeletionTarget.UPLOAD, ofA.upload().value());
        test.plan(b, DeletionTarget.DOCUMENT, ofA.documents().getFirst().value());

        test.run().round();

        assertNothingOfAWent();
        assertEquals(List.of("LISTED DONE", "LISTED DONE"), test.states(b));
        // The entries name the vault of B, so they take nothing of A after a restore either.
        String vaultOfB = test.users.load(b).id().value().toString();
        test.list.entries.values().forEach(entry -> assertTrue(entry.contains(vaultOfB), entry));
    }

    /** The files that wait in the vault of A are the work of a task of A. */
    @Test
    void theMarkedFilesOfAnotherVaultStay() {
        test.users.with(
                a,
                (tx, vault) -> {
                    test.rows.delete(tx, vault, ofA.upload());
                    return "";
                });
        Rows ofB = test.upload(b, 1);
        test.plan(b, DeletionTarget.UPLOAD, ofB.upload().value());

        test.run().round();

        assertEquals("0 0 0 1 1", test.counts(a));
        assertTrue(test.store.files.containsKey(ofA.name()));
        assertEquals("0 0 0 0 0", test.counts(b));
    }

    /** Else the list would delete the record of A after a restore. */
    @Test
    void theDatabaseRefusesATaskWithTheVaultOfAnother() {
        VaultRef vaultOfA = test.users.load(a);

        assertThrows(
                Refusal.class,
                () ->
                        test.users.holds(
                                b,
                                vaultOfA,
                                (tx, vault) -> {
                                    test.deletions.plan(
                                            tx,
                                            vault,
                                            DeletionTarget.UPLOAD,
                                            ofA.upload().value(),
                                            Duration.ZERO);
                                    return true;
                                }));
    }

    /** No way to such a row is known. If there is one, the run stops before each step. */
    @Test
    void aTaskWhoseUserHasAnotherVaultDoesNothing() {
        VaultId vaultOfA = test.users.load(a).id();
        DeletionSteps steps = test.steps(test.rows, test.files, test.store, test.list);
        for (DeletionStep step : List.of(DeletionStep.NEW, DeletionStep.ROWS)) {
            DeletionTask task =
                    new DeletionTask(
                            new TaskRow(
                                    UUID.randomUUID(),
                                    b,
                                    Optional.of(vaultOfA),
                                    DeletionTarget.UPLOAD,
                                    ofA.upload().value(),
                                    step));

            assertThrows(IllegalStateException.class, () -> steps.run(task));
        }

        assertNothingOfAWent();
        assertTrue(test.list.entries.isEmpty());
    }

    private void assertNothingOfAWent() {
        assertEquals("1 1 4 1 0", TestUploads.counts(test.users, a));
        assertTrue(test.store.files.containsKey(ofA.name()));
    }
}
