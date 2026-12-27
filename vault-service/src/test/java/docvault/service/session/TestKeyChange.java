package docvault.service.session;

import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.vault.LockedDataKey;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import java.util.List;
import java.util.Optional;

/** Gives an open vault of {@link TestMemory} its second key, with the real steps for the rows. */
public enum TestKeyChange {
    /** A key change that runs: the data keys still have the old vault key. */
    STARTED,

    /** A key change that is done: each data key has the new vault key, and the old one is gone. */
    DONE;

    private static final DataKeyDao KEYS = new DataKeyDao();

    public void run(TestMemory memory, VaultRef vault) {
        SessionName session = memory.addSession(memory.userOf(vault), TestMemory.IDLE);
        memory.vaults
                .exchangeOf(vault.id())
                .run(
                        session,
                        (tx, ref, old, next) -> {
                            VaultRef changed =
                                    new VaultDao().nextEpoch(tx, ref).orElseThrow().ref();
                            tx.update("UPDATE session.vault_session SET epoch = 2", Binder.NONE);
                            if (this == DONE) {
                                lockAgain(tx, changed, old, next);
                            }
                            return new NewKeyWork.Done<>(
                                    "TEST-done", Optional.of(changed), this == STARTED);
                        });
    }

    private static void lockAgain(Tx tx, VaultRef vault, OpenVault old, OpenVault next) {
        List<LockedDataKey> rows = KEYS.lockOld(tx, vault, 100);
        KEYS.lockAgain(tx, vault, rows.stream().map(row -> next.lockAgain(row, old)).toList());
    }
}
