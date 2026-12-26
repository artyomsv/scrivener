package docvault.service.vault;

import docvault.crypto.KeyBytes;
import docvault.service.accesslog.AccessAction;
import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.vault.Decision.Permitted;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;

/**
 * Passes the check for one action (docs/spec/01, section 14): the person can enter the vault code
 * or the recovery key now, and it opens the vault key that is in memory. {@link FreshChecks} uses
 * it.
 */
@Singleton
class ActionChecks {

    private final OpenVaultChecks openVaults;
    private final CheckEnds ends;
    private final MethodLists lists;
    private final UnlockMethodDao methods;

    @Inject
    ActionChecks(
            OpenVaultChecks openVaults,
            CheckEnds ends,
            MethodLists lists,
            UnlockMethodDao methods) {
        this.openVaults = openVaults;
        this.ends = ends;
        this.lists = lists;
        this.methods = methods;
    }

    /**
     * A wrong key makes the check FAILED.
     *
     * @param body as it came. The caller overwrites it
     */
    CheckView pass(KeyRequest request, byte[] body) {
        return openVaults.run(
                request,
                (tx, vault, check, open) -> pass(tx, request, vault, check.method(), body, open));
    }

    private Decision<CheckView> pass(
            Tx tx, KeyRequest request, VaultRow vault, MethodId id, byte[] body, OpenVault open) {
        if (!lists.isOurs(tx, vault, open)) {
            return damaged(tx, request);
        }
        StoredMethod method =
                methods.all(tx, vault.ref()).stream()
                        .filter(one -> one.id().equals(id))
                        .findFirst()
                        .orElseThrow();
        Optional<KeyBytes> found;
        try (KeyBytes unlockKey = KeyBytes.copyOf(body)) {
            found = VaultKeyTests.open(unlockKey, vault.ref(), method);
        }
        if (found.isEmpty()) {
            return ends.fail(tx, request, ErrorCode.UNLOCK_FAILED);
        }
        try (KeyBytes vaultKey = found.get()) {
            return open.hasKey(vaultKey)
                    ? new Permitted<>(ends.pass(tx, request))
                    : damaged(tx, request);
        }
    }

    private Decision<CheckView> damaged(Tx tx, KeyRequest request) {
        return ends.fail(tx, request, AccessAction.SECURITY_ALARM, ErrorCode.METHOD_LIST_DAMAGED);
    }
}
