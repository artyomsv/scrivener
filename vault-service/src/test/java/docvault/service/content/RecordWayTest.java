package docvault.service.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.content.TestContents.Case;
import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.session.TestMemory;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.NewVersion;
import docvault.service.vault.TestDataKeys;
import docvault.service.vault.dao.VaultRef;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Only the values keep their old versions with their data keys (docs/spec/02, rule K4). */
@Covers("NFR-05")
class RecordWayTest {

    private static final LockedRecords RECORDS = TestDataKeys.records();

    /** One of the two methods of {@link LockedRecords}. */
    private interface Way {
        boolean write(Tx tx, VaultRef ref, OpenVault vault, NewVersion<?> next);
    }

    private static final Way WITHOUT_THE_OLD_KEY =
            (tx, ref, vault, next) -> RECORDS.write(tx, ref, vault, next, row -> true);

    private static final Way BESIDE =
            (tx, ref, vault, next) -> RECORDS.writeBeside(tx, ref, vault, next, row -> true);

    @Test
    void onlyTheValuesKeepTheirVersions() {
        List<String> kept =
                TestContents.all().stream()
                        .map(Case::format)
                        .filter(RecordFormat::keepsVersions)
                        .map(RecordFormat::recordType)
                        .toList();

        assertEquals(List.of("value_set"), kept);
    }

    @Test
    void theOtherWayIsRefusedForEachRecordType() {
        try (TestMemory memory = new TestMemory(1)) {
            VaultRef vault = memory.open();
            for (Case<?> entry : TestContents.all()) {
                Way wrong = entry.format().keepsVersions() ? WITHOUT_THE_OLD_KEY : BESIDE;

                assertThrows(
                        IllegalArgumentException.class,
                        () -> write(memory, vault, wrong, next(entry)),
                        entry.format().recordType());
            }
        }
    }

    private static boolean write(TestMemory memory, VaultRef vault, Way way, NewVersion<?> next) {
        return memory.vaults.withVault(
                vault.id(), (tx, ref, open) -> way.write(tx, ref, open, next));
    }

    private static <T> NewVersion<T> next(Case<T> entry) {
        return new NewVersion<>(entry.format(), UUID.randomUUID(), 1, entry.content());
    }
}
