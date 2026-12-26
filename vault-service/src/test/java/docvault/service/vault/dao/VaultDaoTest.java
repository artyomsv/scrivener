package docvault.service.vault.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.service.db.OneConnection;
import docvault.service.db.Tx;
import docvault.service.vault.VaultId;
import docvault.service.web.Refusal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class VaultDaoTest {

    private static final String A = "TEST-dao-a";
    private static final String B = "TEST-dao-b";
    private static final String WITHOUT_VAULT = "TEST-dao-c";
    private static final UUID VAULT_OF_A = UUID.randomUUID();
    private static final UUID VAULT_OF_B = UUID.randomUUID();

    private static final VaultDao DAO = new VaultDao();

    private static OneConnection connection;

    @BeforeAll
    static void addTwoVaults() {
        connection = new OneConnection();
        for (String user : List.of(A, B, WITHOUT_VAULT)) {
            connection.asUser(user, tx -> addUser(tx, user));
        }
        connection.asUser(A, tx -> addVault(tx, VAULT_OF_A, A, 1));
        connection.asUser(B, tx -> addVault(tx, VAULT_OF_B, B, 2));
    }

    @AfterAll
    static void deleteAll() {
        for (String user : List.of(A, B, WITHOUT_VAULT)) {
            connection.asUser(user, tx -> tx.update("DELETE FROM vault.vault", statement -> {}));
            connection.asUser(user, tx -> tx.update("DELETE FROM vault.app_user", statement -> {}));
        }
        connection.close();
    }

    @Test
    void aUserLoadsOnlyTheOwnVault() {
        VaultRef vaultOfA = connection.asUser(A, DAO::mine).orElseThrow();
        VaultRef vaultOfB = connection.asUser(B, DAO::mine).orElseThrow();

        assertEquals(new VaultId(VAULT_OF_A), vaultOfA.id());
        assertEquals(1, vaultOfA.epoch());
        assertEquals(new VaultId(VAULT_OF_B), vaultOfB.id());
        assertEquals(2, vaultOfB.epoch());
    }

    /** The restart of the set-up asks for the state first. This is the second wall. */
    @Test
    void theDeletionForTheSetUpLeavesAnActiveVault() {
        connection.asUser(
                A,
                tx ->
                        tx.update(
                                """
                                UPDATE vault.vault SET state = 'ACTIVE',
                                       method_list_check = sha256('TEST'), locked_content = '\\x01'
                                """,
                                statement -> {}));

        VaultRef vault = connection.asUser(A, DAO::mine).orElseThrow();
        boolean isDeleted = connection.asUser(A, tx -> DAO.deleteSetUp(tx, vault));
        assertFalse(isDeleted);

        assertEquals(vault.id(), connection.asUser(A, DAO::mine).orElseThrow().id());
        connection.asUser(
                A,
                tx ->
                        tx.update(
                                """
                                UPDATE vault.vault SET state = 'SETUP',
                                       method_list_check = NULL, locked_content = NULL
                                """,
                                statement -> {}));
    }

    @Test
    void noVaultAndNoUserGiveTheSameEmptyAnswer() {
        assertEquals(Optional.empty(), connection.asUser(WITHOUT_VAULT, DAO::mine));
        assertEquals(Optional.empty(), connection.asUser("TEST-dao-unknown", DAO::mine));
    }

    /** The worker has no right on the epoch, so it cannot get the proof of any vault. */
    @Test
    void theWorkerLoadsNoVault() {
        assertThrows(
                Refusal.class,
                () -> connection.of(() -> A).asWorker(tx -> DAO.mine(tx).isPresent()));
    }

    private static int addUser(Tx tx, String user) {
        return tx.update(
                "INSERT INTO vault.app_user (sub, log_user_id) VALUES (?, gen_random_uuid())",
                statement -> statement.setString(1, user));
    }

    private static int addVault(Tx tx, UUID id, String owner, int epoch) {
        return tx.update(
                "INSERT INTO vault.vault (id, owner_sub, epoch) VALUES (?, ?, ?)",
                statement -> {
                    statement.setObject(1, id);
                    statement.setString(2, owner);
                    statement.setInt(3, epoch);
                });
    }
}
