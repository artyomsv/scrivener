package docvault.service.vault;

import docvault.crypto.KeyBytes;
import docvault.service.accesslog.AccessAction;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.log.AlarmKind;
import docvault.service.session.OpenVaults;
import docvault.service.session.VaultKeys;
import docvault.service.vault.Decision.Permitted;
import docvault.service.vault.Decision.Refused;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.UnlockCheckDao;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Takes the unlock key of a check with the purpose UNLOCK and opens the vault (docs/spec/01,
 * section 8). There are two transactions. The first one tests the key, and a wrong key is stored
 * there. The second one is that of the session: it asks all rules again and uses the check. So one
 * check gives one session, also when its key comes twice at the same time.
 */
@Singleton
class Unlocks {

    /** What the right key gave. The keys are closed at the end of the request. */
    private record Opened(
            VaultRow vault, StoredMethod method, VaultKeys keys, List<AlarmKind> alarms) {}

    private final Sql sql;
    private final UnlockChecks rules;
    private final CheckEnds ends;
    private final UnlockCheckDao checks;
    private final VaultDao vaults;
    private final UnlockMethodDao methods;
    private final DataKeyDao dataKeys;
    private final OpenVaults openVaults;
    private final OldKeys oldKeys;
    private final RestoredMethods restored;

    @Inject
    Unlocks(
            Sql sql,
            UnlockChecks rules,
            CheckEnds ends,
            UnlockCheckDao checks,
            VaultDao vaults,
            UnlockMethodDao methods,
            DataKeyDao dataKeys,
            OpenVaults openVaults,
            OldKeys oldKeys,
            RestoredMethods restored) {
        this.sql = sql;
        this.rules = rules;
        this.ends = ends;
        this.checks = checks;
        this.vaults = vaults;
        this.methods = methods;
        this.dataKeys = dataKeys;
        this.openVaults = openVaults;
        this.oldKeys = oldKeys;
        this.restored = restored;
    }

    /**
     * Opens the vault for this browser. After a refusal there is no session and no cookie.
     *
     * @param body as it came. The caller overwrites it
     */
    CheckView unlock(KeyRequest request, byte[] body) {
        // A transaction can run twice, so there can be more than one.
        List<KeyBytes> vaultKeys = new ArrayList<>();
        try {
            Opened opened =
                    CheckEnds.resultOf(sql.asUser(tx -> test(tx, request, body, vaultKeys)));
            CheckView view =
                    ends.startSession(
                            request,
                            opened.vault().ref(),
                            opened.keys(),
                            tx -> use(tx, request, opened));
            OldKeys.tell(opened.alarms());
            return view;
        } finally {
            vaultKeys.forEach(KeyBytes::close);
        }
    }

    /** All steps of section 8.3. UnlockChecks has locked the row of the vault. */
    private Decision<Opened> test(
            Tx tx, KeyRequest request, byte[] body, List<KeyBytes> vaultKeys) {
        boolean isUnlock =
                checks.mine(tx, request.check(), request.owner().sid())
                        .filter(row -> row.purpose() == CheckPurpose.UNLOCK)
                        .isPresent();
        Decision<UnlockCheck> head =
                rules.accept(
                        tx, request.owner(), request.isOpen(), request.check(), request.head());
        return switch (head) {
            case Refused<UnlockCheck>(ErrorCode code) -> {
                if (isUnlock && code == ErrorCode.UNLOCK_FAILED) {
                    ends.add(tx, AccessAction.VAULT_UNLOCK_FAILED);
                }
                yield new Refused<>(code);
            }
            // The other purposes come with their own tickets. Their check stays as it is.
            case Permitted<UnlockCheck>(UnlockCheck check) ->
                    isUnlock
                            ? testKey(tx, request, check.method(), body, vaultKeys)
                            : new Refused<>(ErrorCode.STATE_CONFLICT);
        };
    }

    private Decision<Opened> testKey(
            Tx tx, KeyRequest request, MethodId id, byte[] body, List<KeyBytes> vaultKeys) {
        VaultRow vault = vaults.myRow(tx).orElseThrow();
        List<StoredMethod> all = methods.all(tx, vault.ref());
        StoredMethod method =
                all.stream().filter(one -> one.id().equals(id)).findFirst().orElseThrow();
        Optional<KeyBytes> found;
        try (KeyBytes unlockKey = KeyBytes.copyOf(body)) {
            found = VaultKeyTests.open(unlockKey, vault.ref(), method);
        }
        if (found.isEmpty()) {
            return ends.fail(
                    tx, request, AccessAction.VAULT_UNLOCK_FAILED, ErrorCode.UNLOCK_FAILED);
        }
        KeyBytes vaultKey = found.get();
        vaultKeys.add(vaultKey);
        boolean isRight =
                VaultKeyTests.pass(
                        vaultKey,
                        vault,
                        all,
                        vaults.proof(tx, vault.ref()),
                        dataKeys.one(tx, vault.ref(), VaultKeyTests.contentOf(vault)));
        if (!isRight || openVaults.hasOtherKey(vault.ref(), vaultKey)) {
            return damaged(tx, request);
        }
        OldKeys.Found old = oldKeys.find(tx, vault.ref(), vaultKey);
        old.key().ifPresent(vaultKeys::add);
        if (!old.isComplete()) {
            return damaged(tx, request);
        }
        return new Permitted<>(
                new Opened(vault, method, new VaultKeys(vaultKey, old.key()), old.alarms()));
    }

    private Decision<Opened> damaged(Tx tx, KeyRequest request) {
        return ends.fail(tx, request, AccessAction.SECURITY_ALARM, ErrorCode.METHOD_LIST_DAMAGED);
    }

    /** What belongs to the row of the new session. */
    private CheckView use(Tx tx, KeyRequest request, Opened opened) {
        CheckView view = ends.use(tx, request);
        methods.used(tx, opened.vault().ref(), opened.method().id());
        if (opened.method().kind() == MethodKind.RECOVERY_KEY) {
            ends.add(tx, AccessAction.RECOVERY_KEY_USED);
        }
        VaultRef vault = opened.vault().ref();
        if (restored.of(tx, vault, methods.all(tx, vault)).containsKey(opened.method().id())) {
            ends.add(tx, AccessAction.OLD_METHOD_USED);
        }
        opened.alarms().forEach(kind -> ends.add(tx, AccessAction.SECURITY_ALARM));
        return view;
    }
}
