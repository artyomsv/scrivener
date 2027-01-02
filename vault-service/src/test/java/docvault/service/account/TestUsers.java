package docvault.service.account;

import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.dao.AccessLogDao;
import docvault.service.account.dao.UserDao;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.db.Work;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** New people for one test class, and their rows in the shared database. */
public final class TestUsers implements AutoCloseable {

    private final OneConnection connection = new OneConnection();
    private final List<String> subs = new ArrayList<>();
    private final String start;

    public TestUsers() {
        this("TEST-");
    }

    private TestUsers(String start) {
        this.start = start;
    }

    /** Each "sub" has the form of Keycloak. An entry of the delete list takes no other one. */
    public static TestUsers withIdsOfKeycloak() {
        return new TestUsers("");
    }

    /** A "sub" that no other test has. The row comes with the first call of the person. */
    public String add() {
        String sub = start + UUID.randomUUID();
        subs.add(sub);
        return sub;
    }

    /** A user with this ID of the real Keycloak. {@link #close} deletes what is left of it. */
    void addKnown(String sub) {
        subs.add(sub);
    }

    /** All rows of the user, each as "language state". */
    List<String> rowsOf(String sub) {
        return connection.asUser(
                sub,
                tx ->
                        tx.list(
                                "SELECT language, state FROM vault.app_user",
                                Binder.NONE,
                                row -> row.getString(1) + " " + row.getString(2)));
    }

    String logUserIdOf(String sub) {
        return connection
                .asUser(
                        sub,
                        tx ->
                                tx.one(
                                        "SELECT log_user_id FROM vault.app_user",
                                        Binder.NONE,
                                        row -> row.getString(1)))
                .orElseThrow();
    }

    void change(String sub, String language, UserState state) {
        connection.asUser(
                sub,
                tx ->
                        tx.update(
                                "UPDATE vault.app_user SET language = ?, state = ?",
                                statement -> {
                                    statement.setString(1, language);
                                    statement.setString(2, state.name());
                                }));
    }

    /** The limit of the AI cost, also one over the maximum of the operator. */
    public void setMonthLimit(String sub, long micros) {
        connection.asUser(
                sub,
                tx ->
                        tx.update(
                                "UPDATE vault.app_user SET month_limit_micros = ?",
                                statement -> statement.setLong(1, micros)));
    }

    /** The row that the first call of the person makes. */
    public void addRow(String sub) {
        connection.asUser(
                sub,
                tx -> {
                    new UserDao().create(tx, new LogUserId(UUID.randomUUID()));
                    return true;
                });
    }

    /** The two locked values are only there because an active vault needs them. */
    public void addVault(String sub, String state) {
        connection.asUser(
                sub,
                tx ->
                        tx.update(
                                """
                                INSERT INTO vault.vault
                                  (id, owner_sub, state, method_list_check, locked_content)
                                VALUES (gen_random_uuid(), ?, ?, ?, ?)
                                """,
                                statement -> {
                                    statement.setString(1, sub);
                                    statement.setString(2, state);
                                    statement.setBytes(3, new byte[32]);
                                    statement.setBytes(4, new byte[32]);
                                }));
    }

    /** The vault that the service made becomes one of {@link #addVault}. */
    void activateVault(String sub) {
        connection.asUser(
                sub,
                tx ->
                        tx.update(
                                """
                                UPDATE vault.vault
                                   SET state = 'ACTIVE', method_list_check = ?, locked_content = ?
                                """,
                                statement -> {
                                    statement.setBytes(1, new byte[32]);
                                    statement.setBytes(2, new byte[32]);
                                }));
    }

    /** The line stays in the database, because the service cannot delete one. */
    public void addLogLine(String sub) {
        AccessEvent event =
                new AccessEvent(
                        AccessAction.LOGIN, Optional.empty(), Optional.empty(), Optional.empty());
        connection.asUser(
                sub,
                tx -> {
                    new AccessLogDao().add(tx, event);
                    return true;
                });
    }

    /** One transaction of this user. */
    public <T> T asUser(String sub, Work<T> work) {
        return connection.asUser(sub, work);
    }

    /** The statement has a filter, because a test opens the wall of the database. */
    public boolean hasAVault(String sub) {
        String mine =
                """
                SELECT id::text FROM vault.vault
                 WHERE owner_sub = current_setting('docvault.sub')
                """;
        return !texts(sub, mine).isEmpty();
    }

    void changeVault(String sub, int version) {
        connection.asUser(
                sub,
                tx ->
                        tx.update(
                                "UPDATE vault.vault SET version = ?",
                                statement -> statement.setInt(1, version)));
    }

    void deleteVault(String sub) {
        connection.asUser(sub, tx -> tx.update("DELETE FROM vault.vault", Binder.NONE));
    }

    /** The idempotency keys of the user, each as "route record". */
    List<String> keysOf(String sub) {
        return texts(sub, "SELECT route || ' ' || record_id FROM vault.idempotency_key");
    }

    /** All columns of the only key. */
    String keyRowOf(String sub) {
        return texts(sub, "SELECT k::text FROM vault.idempotency_key k").getFirst();
    }

    /** The time until the end of the only key. */
    long secondsOfTheKeyOf(String sub) {
        return Long.parseLong(
                texts(
                                sub,
                                "SELECT extract(epoch FROM expires_at - now())::bigint::text"
                                        + " FROM vault.idempotency_key")
                        .getFirst());
    }

    List<String> texts(String sub, String sql) {
        return connection.asUser(sub, tx -> tx.list(sql, Binder.NONE, row -> row.getString(1)));
    }

    @Override
    public void close() {
        for (String sub : subs) {
            connection.asUser(
                    sub, tx -> tx.update("DELETE FROM vault.idempotency_key", Binder.NONE));
            connection.asUser(sub, tx -> tx.update("DELETE FROM vault.deletion_task", Binder.NONE));
            // The vault does not take these rows with it, because they name files in S3.
            connection.asUser(sub, tx -> tx.update("DELETE FROM vault.stored_object", Binder.NONE));
            connection.asUser(sub, tx -> tx.update("DELETE FROM vault.vault", Binder.NONE));
            connection.asUser(sub, tx -> tx.update("DELETE FROM vault.app_user", Binder.NONE));
        }
        connection.close();
    }
}
