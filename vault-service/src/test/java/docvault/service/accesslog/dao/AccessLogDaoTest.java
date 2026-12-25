package docvault.service.accesslog.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLogEntry;
import docvault.service.accesslog.LockReason;
import docvault.service.db.OneConnection;
import docvault.service.db.Tx;
import docvault.service.web.Page;
import docvault.service.web.PageParams;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

@Covers("NFR-15")
class AccessLogDaoTest {

    private static final String A = "TEST-log-dao-a";
    private static final String B = "TEST-log-dao-b";
    private static final PageParams ALL = new PageParams(0, 100);

    private static final AccessLogDao DAO = new AccessLogDao();

    private static OneConnection connection;

    /** Ends each test, so that its transaction changes nothing. */
    private static final class EndOfTest extends RuntimeException {
        private static final long serialVersionUID = 1;
    }

    @BeforeAll
    static void connect() {
        connection = new OneConnection();
    }

    @AfterAll
    static void close() {
        connection.close();
    }

    @Test
    void aLineComesBackAsItWasWritten() {
        UUID record = UUID.randomUUID();
        UUID session = UUID.randomUUID();
        AccessEvent opened =
                new AccessEvent(
                        AccessAction.DOCUMENT_OPENED,
                        Optional.empty(),
                        Optional.of(record),
                        Optional.of(session));

        rolledBack(tx -> {
            DAO.add(tx, opened);

            assertEquals(List.of(opened), events(DAO.page(tx, ALL)));
        });
    }

    /** The database has its own checks of both words. */
    @Test
    void theDatabaseTakesEachActionAndEachReason() {
        rolledBack(tx -> {
            for (AccessAction action : AccessAction.values()) {
                if (action != AccessAction.VAULT_LOCKED) {
                    DAO.add(tx, event(action));
                }
            }
            for (LockReason reason : LockReason.values()) {
                DAO.add(tx, locked(reason));
            }

            int lines = AccessAction.values().length - 1 + LockReason.values().length;
            assertEquals(lines, DAO.page(tx, ALL).total());
        });
    }

    @Test
    void aPageStartsWithTheNewestLine() {
        AccessEvent first = event(AccessAction.LOGIN);
        AccessEvent second = event(AccessAction.VAULT_UNLOCKED);
        AccessEvent third = locked(LockReason.IDLE);

        rolledBack(tx -> {
            for (AccessEvent event : List.of(first, second, third)) {
                DAO.add(tx, event);
            }

            Page<AccessLogEntry> newest = DAO.page(tx, new PageParams(0, 2));
            assertEquals(List.of(third, second), events(newest));
            assertEquals(3, newest.total());
            assertEquals(List.of(first), events(DAO.page(tx, new PageParams(2, 2))));

            Page<AccessLogEntry> behindTheEnd = DAO.page(tx, new PageParams(3, 2));
            assertEquals(List.of(), events(behindTheEnd));
            assertEquals(3, behindTheEnd.total());
        });
    }

    @Test
    void aUserReadsOnlyTheOwnLines() {
        rolledBack(tx -> {
            DAO.add(tx, event(AccessAction.LOGIN));

            actAs(tx, B);
            assertEquals(0, DAO.page(tx, ALL).total());
            assertEquals(List.of(), events(DAO.page(tx, ALL)));
            DAO.add(tx, event(AccessAction.LOGOUT));
            assertEquals(List.of(event(AccessAction.LOGOUT)), events(DAO.page(tx, ALL)));

            actAs(tx, A);
            assertEquals(List.of(event(AccessAction.LOGIN)), events(DAO.page(tx, ALL)));
        });
    }

    /** Else an action could end without its line, and nobody would see it. */
    @Test
    void noLineIsLostInSilence() {
        rolledBack(tx -> {
            actAs(tx, "TEST-log-dao-unknown");

            assertThrows(IllegalStateException.class, () -> DAO.add(tx, event(AccessAction.LOGIN)));
        });
    }

    /** A new method needs a decision in part 02, section 5. */
    @Test
    void theDaoHasOnlyAddAndPage() {
        assertEquals(
                List.of("add", "page"),
                Arrays.stream(AccessLogDao.class.getDeclaredMethods())
                        .filter(method -> !method.isSynthetic())
                        .filter(method -> !Modifier.isPrivate(method.getModifiers()))
                        .map(Method::getName)
                        .sorted()
                        .toList());
    }

    /** The app may delete no line, so a test ends without a commit. It starts as user A. */
    private static void rolledBack(Consumer<Tx> test) {
        assertThrows(
                EndOfTest.class,
                () ->
                        connection.asUser(
                                B,
                                tx -> {
                                    addUser(tx);
                                    actAs(tx, A);
                                    addUser(tx);
                                    test.accept(tx);
                                    throw new EndOfTest();
                                }));
    }

    private static void addUser(Tx tx) {
        tx.update(
                "INSERT INTO vault.app_user (sub, log_user_id)"
                        + " VALUES (current_setting('docvault.sub'), gen_random_uuid())",
                statement -> {});
    }

    /** Another user in the same transaction. Only a test can do this. */
    private static void actAs(Tx tx, String user) {
        tx.one(
                "SELECT set_config('docvault.sub', ?, true)",
                statement -> statement.setString(1, user),
                row -> row.getString(1));
    }

    private static AccessEvent event(AccessAction action) {
        return new AccessEvent(action, Optional.empty(), Optional.empty(), Optional.empty());
    }

    private static AccessEvent locked(LockReason reason) {
        return new AccessEvent(
                AccessAction.VAULT_LOCKED, Optional.of(reason), Optional.empty(), Optional.empty());
    }

    private static List<AccessEvent> events(Page<AccessLogEntry> page) {
        return page.items().stream().map(AccessLogEntry::event).toList();
    }
}
