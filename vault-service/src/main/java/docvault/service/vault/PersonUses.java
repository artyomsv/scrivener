package docvault.service.vault;

import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.vault.dao.VaultRef;
import java.util.Set;
import java.util.UUID;

/**
 * A feature with records that name a person of the vault. It has one bean of this type, and the
 * change of the persons asks all of them.
 *
 * <p>Such a feature calls {@link Vaults#holdRow} before it reads the persons and writes a record
 * with one of them. Else the person can go away in between (docs/spec/03, section 9).
 */
public interface PersonUses {

    /** True when a record of the feature names one of these persons. */
    boolean isAnyUsed(Tx tx, VaultRef vault, OpenVault open, Set<UUID> persons);
}
