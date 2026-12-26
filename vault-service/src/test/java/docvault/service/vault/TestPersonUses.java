package docvault.service.vault;

import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Singleton;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Stands for a feature whose records name these persons. */
@Singleton
public class TestPersonUses implements PersonUses {

    final Set<UUID> used = ConcurrentHashMap.newKeySet();

    @Override
    public boolean isAnyUsed(Tx tx, VaultRef vault, OpenVault open, Set<UUID> persons) {
        return persons.stream().anyMatch(used::contains);
    }
}
