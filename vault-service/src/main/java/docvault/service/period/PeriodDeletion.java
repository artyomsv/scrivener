package docvault.service.period;

import docvault.service.db.Tx;
import docvault.service.period.dao.PeriodDao;
import docvault.service.vault.DataKeys;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Deletes a period with its return, its frozen copies and the data keys of all of them
 * (docs/spec/02, section 14.1). The documents of the year are not part of it.
 *
 * <p>No path calls it yet. The first one must hold the row of the vault before (rule R4): a batch
 * of a key change holds many data keys, so without it the two can wait for each other. A change of
 * a return must take the vault first too from then on.
 */
@Singleton
class PeriodDeletion {

    private final PeriodDao periods;
    private final DataKeys keys;

    @Inject
    PeriodDeletion(PeriodDao periods, DataKeys keys) {
        this.periods = periods;
        this.keys = keys;
    }

    /** False when the vault has no such period. */
    boolean delete(Tx tx, VaultRef vault, PeriodId id) {
        keys.deleteAll(tx, vault, periods.lockAll(tx, vault, id));
        return periods.delete(tx, vault, id);
    }
}
