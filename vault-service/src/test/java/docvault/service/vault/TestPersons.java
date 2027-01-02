package docvault.service.vault;

import docvault.service.db.Tx;
import docvault.service.vault.VaultContentV1.Person;
import docvault.service.vault.VaultContentV1.Role;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Really locked persons in the vault of the user of a transaction. A vault of TestUnlock opens
 * them.
 */
public final class TestPersons {

    private TestPersons() {}

    /** Writes version 1 of the content again, with only this new person. */
    public static UUID add(Tx tx) {
        Person person =
                new Person(UUID.randomUUID(), "TEST-person", Role.PRIMARY, Optional.empty());
        write(tx, new VaultContentV1(Optional.empty(), Optional.empty(), List.of(person)));
        return person.personId();
    }

    /** Writes version 1 of the content again. Gives the ID of the vault. */
    public static UUID write(Tx tx, VaultContentV1 content) {
        VaultDao vaults = new VaultDao();
        VaultRef vault = vaults.mine(tx).orElseThrow();
        UUID id = vault.id().value();
        tx.update(
                "DELETE FROM vault.data_key WHERE record_type = 'vault' AND record_id = ?",
                statement -> statement.setObject(1, id));
        tx.update(
                "UPDATE vault.vault SET version = 1 WHERE id = ?",
                statement -> statement.setObject(1, id));
        byte[] locked = TestKeys.lockNew(tx, vault, new VaultFormat(), id, content);
        if (!vaults.saveContent(tx, vault, locked)) {
            throw new IllegalStateException("the vault has another key now");
        }
        return id;
    }
}
