package docvault.service.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.content.TestContents.Case;
import docvault.service.db.Binder;
import docvault.service.db.TestDatabase.Role;
import docvault.service.db.TestSql;
import docvault.service.log.LogLines;
import docvault.service.session.OpenVault;
import docvault.service.session.TestKeyChange;
import docvault.service.session.TestMemory;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.NewVersion;
import docvault.service.vault.TestDataKeys;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.vertx.core.json.JsonObject;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * A record that somebody put below another row of the same vault is refused (docs/spec/02, section
 * 10.1). Its lock still opens, because the check data name the vault and not the row above.
 */
@Covers({"NFR-05", "NFR-13"})
class MovedRecordTest {

    private static final LockedRecords RECORDS = TestDataKeys.records();

    /** Each table with a locked content that hangs on a row of another table than the vault. */
    private static final String BELOW_A_ROW =
            """
            SELECT DISTINCT child.relname
              FROM pg_constraint link
              JOIN pg_class child ON child.oid = link.conrelid
              JOIN pg_class parent ON parent.oid = link.confrelid
              JOIN pg_attribute content ON content.attrelid = child.oid
             WHERE link.contype = 'f'
               AND child.relnamespace = 'vault'::regnamespace
               AND content.attname = 'locked_content'
               AND parent.relname NOT IN ('vault', 'app_user')
             ORDER BY child.relname
            """;

    private final TestMemory memory = new TestMemory(1);

    @AfterEach
    void close() {
        memory.close();
    }

    static List<BelowRow<?>> kinds() {
        return BelowRow.all();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("kinds")
    void aRecordBelowAnotherRowIsRefused(BelowRow<?> kind) throws SQLException {
        VaultRef vault = memory.open();
        UUID parent = kind.addParent(memory, vault);
        UUID other = kind.addParent(memory, vault);
        UUID id = add(vault, kind, parent);
        assertEquals(parent, open(vault, kind, id));

        move(kind, id, other);
        List<JsonObject> log =
                LogLines.of(() -> {
                    Refusal refusal = assertThrows(Refusal.class, () -> open(vault, kind, id));
                    assertEquals(ErrorCode.INTERNAL_ERROR, refusal.code());
                });

        assertLogged(log, kind, List.of(vault.id().value(), id, parent, other));
        move(kind, id, parent);
        assertEquals(parent, open(vault, kind, id));
    }

    static Stream<Arguments> kindsInAKeyChange() {
        return kinds().stream()
                .flatMap(kind ->
                        Stream.of(TestKeyChange.values())
                                .map(change -> Arguments.of(kind, change)));
    }

    /** It locks only the data key again. The content still names the row above. */
    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("kindsInAKeyChange")
    void aKeyChangeLeavesEachRecordBelowItsRow(BelowRow<?> kind, TestKeyChange change)
            throws SQLException {
        VaultRef vault = memory.open();
        UUID parent = kind.addParent(memory, vault);
        UUID other = kind.addParent(memory, vault);
        UUID id = add(vault, kind, parent);

        change.run(memory, vault);

        assertEquals(change == TestKeyChange.DONE ? 2 : 1, keyEpoch(vault, kind, id));
        assertEquals(parent, open(vault, kind, id));
        move(kind, id, other);
        Refusal refusal = assertThrows(Refusal.class, () -> open(vault, kind, id));
        assertEquals(ErrorCode.INTERNAL_ERROR, refusal.code());
        assertEquals(Optional.empty(), Optional.ofNullable(refusal.getCause()), "it did open");
    }

    /** A new table is red here until its content names the row above it. */
    @Test
    void eachRecordBelowARowNamesIt() {
        VaultRef vault = memory.open();
        List<String> tables =
                memory.users.asUser(
                        memory.userOf(vault),
                        tx -> tx.list(BELOW_A_ROW, Binder.NONE, row -> row.getString(1)));

        assertEquals(
                tables,
                TestContents.all().stream()
                        .filter(entry -> parentOf(entry).isPresent())
                        .map(entry -> entry.format().recordType())
                        .sorted()
                        .toList());
        assertEquals(tables, kinds().stream().map(BelowRow::toString).sorted().toList());
    }

    /** Else a caller could forget the row above. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("kinds")
    void theWayWithoutTheRowAboveIsRefused(BelowRow<?> kind) {
        VaultRef vault = memory.open();
        UUID id = add(vault, kind, kind.addParent(memory, vault));

        assertThrows(IllegalArgumentException.class, () -> openAlone(vault, kind, id));
    }

    private static <T> Optional<UUID> parentOf(Case<T> entry) {
        return entry.format().parentOf(entry.content());
    }

    private static void assertLogged(List<JsonObject> log, BelowRow<?> kind, List<UUID> secrets) {
        assertEquals(
                List.of("record_moved " + kind),
                log.stream()
                        .map(line -> line.getString("event") + " " + line.getString("recordType"))
                        .toList());
        for (UUID secret : secrets) {
            assertFalse(log.toString().contains(secret.toString()), log::toString);
        }
    }

    private <T> UUID add(VaultRef vault, BelowRow<T> kind, UUID parent) {
        UUID id = UUID.randomUUID();
        NewVersion<T> first = new NewVersion<>(kind.format(), id, 1, kind.content(parent));
        return memory.vaults.withVault(
                vault.id(),
                (tx, ref, open) -> {
                    if (kind.format().keepsVersions()) {
                        RECORDS.writeBeside(
                                tx, ref, open, first, row -> kind.add(tx, ref, id, parent, row));
                    } else {
                        RECORDS.write(
                                tx, ref, open, first, row -> kind.add(tx, ref, id, parent, row));
                    }
                    return id;
                });
    }

    /** What the content says about the row above. */
    private <T> UUID open(VaultRef vault, BelowRow<T> kind, UUID id) {
        return memory.vaults.withVault(
                vault.id(), (tx, ref, open) -> opened(open, kind, kind.row(tx, id)));
    }

    private int keyEpoch(VaultRef vault, BelowRow<?> kind, UUID id) {
        return memory.vaults.withVault(
                vault.id(), (tx, ref, open) -> kind.row(tx, id).record().keyEpoch());
    }

    private <T> T openAlone(VaultRef vault, BelowRow<T> kind, UUID id) {
        return memory.vaults.withVault(
                vault.id(),
                (tx, ref, open) -> RECORDS.open(open, kind.format(), kind.row(tx, id).record()));
    }

    private static <T> UUID opened(OpenVault open, BelowRow<T> kind, BelowRow.Row row) {
        LockedRecord record = row.record();
        T content = RECORDS.openBelow(open, kind.format(), record, row.parent());
        return kind.format().parentOf(content).orElseThrow();
    }

    /** The owner role is under the policies too, so they are off inside of this transaction. */
    private static void move(BelowRow<?> kind, UUID id, UUID parent) throws SQLException {
        TestSql.run(
                Role.MIGRATE,
                """
                BEGIN;
                ALTER TABLE vault.%1$s NO FORCE ROW LEVEL SECURITY;
                UPDATE vault.%1$s SET %2$s = '%3$s' WHERE id = '%4$s';
                ALTER TABLE vault.%1$s FORCE ROW LEVEL SECURITY;
                COMMIT
                """
                        .formatted(kind, kind.column(), parent, id));
    }
}
