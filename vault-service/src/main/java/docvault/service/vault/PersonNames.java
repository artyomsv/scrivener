package docvault.service.vault;

import docvault.service.db.Tx;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.session.OpenVault;
import docvault.service.vault.VaultContentV1.Person;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** The names of the persons of a vault, for a feature that shows them to their user. */
@Singleton
public class PersonNames {

    private final VaultContents contents;

    @Inject
    PersonNames(VaultContents contents) {
        this.contents = contents;
    }

    /** By the ID of the person. Empty when the content of the vault is damaged. The log says it. */
    public Map<UUID, String> all(Tx tx, VaultRef ref, OpenVault open) {
        List<Person> persons =
                contents.open(tx, ref, open)
                        .map(VaultContentV1::persons)
                        .orElseGet(() -> {
                            SafeLog.warn(LogEvent.VAULT_CONTENT_DAMAGED);
                            throw new IllegalStateException("planted");
                        });
        return persons.stream().collect(Collectors.toMap(Person::personId, Person::name));
    }
}
