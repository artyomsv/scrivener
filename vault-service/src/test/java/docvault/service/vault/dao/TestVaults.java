package docvault.service.vault.dao;

import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.db.Tx;
import docvault.service.db.Work;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Made-up users, each with a vault, for the tests of the DAOs. */
public final class TestVaults implements AutoCloseable {

    /** Work with the vault of the user of the transaction. */
    public interface VaultWork<T> {
        T in(Tx tx, VaultRef vault);
    }

    /** The same with a yes or no as its answer. */
    public interface VaultQuestion {
        boolean ask(Tx tx, VaultRef vault);
    }

    private static final VaultDao DAO = new VaultDao();

    private final OneConnection connection;
    private final List<String> subs = new ArrayList<>();

    public TestVaults() {
        this(new OneConnection());
    }

    public TestVaults(OneConnection connection) {
        this.connection = connection;
    }

    /** The "sub" of a new user with a vault of epoch 1. */
    public String add() {
        return add("TEST-" + UUID.randomUUID());
    }

    /** With an ID of Keycloak. An entry of the delete list takes no other one. */
    public String addWithIdOfKeycloak() {
        return add(UUID.randomUUID().toString());
    }

    private String add(String sub) {
        connection.asUser(
                sub,
                tx ->
                        tx.update(
                                "INSERT INTO vault.app_user (sub, log_user_id)"
                                        + " VALUES (?, gen_random_uuid())",
                                statement -> statement.setString(1, sub)));
        connection.asUser(
                sub,
                tx ->
                        tx.update(
                                "INSERT INTO vault.vault (id, owner_sub)"
                                        + " VALUES (gen_random_uuid(), ?)",
                                statement -> statement.setString(1, sub)));
        subs.add(sub);
        return sub;
    }

    public <T> T asUser(String sub, Work<T> work) {
        return connection.asUser(sub, work);
    }

    /** With the worker role, which has no user. */
    public <T> T asWorker(Work<T> work) {
        return connection.of(() -> "").asWorker(work);
    }

    public <T> T with(String sub, VaultWork<T> work) {
        return connection.asUser(sub, tx -> work.in(tx, mine(tx)));
    }

    public boolean holds(String sub, VaultQuestion question) {
        return with(sub, question::ask);
    }

    /** With the proof of any vault, also of another user. No code of the service can do this. */
    public boolean holds(String sub, VaultRef vault, VaultQuestion question) {
        return connection.asUser(sub, tx -> question.ask(tx, vault));
    }

    /** The vault as it is now. */
    public VaultRef load(String sub) {
        return connection.asUser(sub, TestVaults::mine);
    }

    public static VaultRef mine(Tx tx) {
        return DAO.mine(tx).orElseThrow();
    }

    /** What the first transaction of a key change does to the vault. */
    public static VaultRef raiseEpoch(Tx tx) {
        tx.update("UPDATE vault.vault SET epoch = epoch + 1", Binder.NONE);
        return mine(tx);
    }

    @Override
    public void close() {
        for (String sub : subs) {
            connection.asUser(sub, tx -> tx.update("DELETE FROM vault.deletion_task", Binder.NONE));
            // The vault does not take these rows with it, because they name files in S3.
            connection.asUser(sub, tx -> tx.update("DELETE FROM vault.stored_object", Binder.NONE));
            connection.asUser(sub, tx -> tx.update("DELETE FROM vault.vault", Binder.NONE));
            connection.asUser(sub, tx -> tx.update("DELETE FROM vault.app_user", Binder.NONE));
        }
        connection.close();
    }
}
