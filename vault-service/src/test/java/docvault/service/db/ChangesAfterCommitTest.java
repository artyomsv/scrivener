package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.service.web.Refusal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Which changes leave a transaction, and when (docs/spec/03, section 12.1). */
class ChangesAfterCommitTest {

    private static final String A = "TEST-changes-a";
    private static final String B = "TEST-changes-b";
    private static final UUID ID = UUID.randomUUID();

    private static OneConnection connection;

    /** What came out, each as "user kind version", or "user lost". */
    private final List<String> heard = new ArrayList<>();

    private final Sql sql =
            connection.of(
                    () -> A,
                    new ChangeSink() {
                        @Override
                        public void add(String sub, List<RecordChange> changes) {
                            changes.forEach(change ->
                                    heard.add(sub + " " + change.kind() + " " + change.version()));
                        }

                        @Override
                        public void lose(String sub) {
                            heard.add(sub + " lost");
                        }
                    });

    @BeforeAll
    static void connect() {
        connection = new OneConnection();
    }

    @AfterAll
    static void close() {
        connection.close();
    }

    @Test
    void theChangesComeAfterTheBlock() {
        List<String> inside =
                sql.asUser(tx -> {
                    tx.changed(ChangeKind.FILING, ID, 2);
                    tx.changed(ChangeKind.UNLOCK_METHOD, ID);
                    return List.copyOf(heard);
                });
        assertEquals(List.of(), inside);
        assertEquals(List.of(A + " FILING 2", A + " UNLOCK_METHOD null"), heard);
    }

    @Test
    void aBlockThatFailsSaysNothing() {
        assertThrows(
                ArithmeticException.class,
                () ->
                        sql.asUser(tx -> {
                            tx.changed(ChangeKind.FILING, ID, 2);
                            throw new ArithmeticException("TEST");
                        }));
        assertEquals(List.of(), heard);
    }

    /** The whole block has worked, and only the commit fails. So nothing came before the commit. */
    @Test
    void aBlockThatRunsTwiceSaysItOnce() {
        AtomicInteger runs = new AtomicInteger();
        connection.failNextCommit("40001");
        sql.asUser(tx -> {
            tx.changed(ChangeKind.FILING, ID, runs.incrementAndGet());
            return true;
        });
        assertEquals(List.of(A + " FILING 2"), heard);
    }

    @ParameterizedTest
    @ValueSource(strings = {"08006", "57P01"})
    void afterABrokenCommitNobodyKnowsTheChanges(String state) {
        connection.failNextCommit(state);
        assertThrows(
                Refusal.class,
                () ->
                        sql.asUser(tx -> {
                            tx.changed(ChangeKind.FILING, ID, 2);
                            return true;
                        }));
        assertEquals(List.of(A + " lost"), heard);
        heard.clear();
        connection.failNextCommit(state);
        assertThrows(Refusal.class, () -> sql.asUser(tx -> true));
        assertEquals(List.of(), heard, "a block without a change loses nothing");
    }

    @Test
    void eachChangeGoesToTheUserOfItsRecord() {
        sql.asKnownUser(
                () -> B,
                tx -> {
                    tx.changed(ChangeKind.JOB, ID);
                    return true;
                });
        sql.asWorker(tx -> {
            tx.changedOf(B, ChangeKind.VAULT_SESSION, ID);
            return true;
        });
        assertEquals(List.of(B + " JOB null", B + " VAULT_SESSION null"), heard);
        assertThrows(
                IllegalStateException.class,
                () ->
                        sql.asWorker(tx -> {
                            tx.changed(ChangeKind.JOB, ID);
                            return true;
                        }));
        assertEquals(2, heard.size());
    }

    @ParameterizedTest
    @EnumSource(ChangeKind.class)
    void aVersionIsThereExactlyWhenTheKindHasOne(ChangeKind kind) {
        Integer right = kind.hasVersion() ? 1 : null;
        Integer wrong = kind.hasVersion() ? null : 1;
        assertEquals(right, new RecordChange(kind, ID, right).version());
        assertThrows(IllegalArgumentException.class, () -> new RecordChange(kind, ID, wrong));
    }
}
