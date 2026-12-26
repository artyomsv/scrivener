package docvault.service.vault;

import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.Suite1;
import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLog;
import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.vault.Decision.Permitted;
import docvault.service.vault.Decision.Refused;
import docvault.service.vault.MethodLists.OurList;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * TEST_METHOD (docs/spec/01, section 9): the person enters the saved code once more, and it opens
 * the vault key that is in memory. With a tested code and a tested recovery key, the set-up ends.
 */
@Singleton
class MethodTests {

    private static final Suite1 SUITE = new Suite1();
    private static final VaultContentV1 NO_CONTENT =
            new VaultContentV1(Optional.empty(), Optional.empty(), List.of());

    private final OpenVaultChecks openVaults;
    private final CheckEnds ends;
    private final MethodLists lists;
    private final VaultDao vaults;
    private final UnlockMethodDao methods;
    private final DataKeyDao dataKeys;
    private final AccessLog log;

    @Inject
    MethodTests(
            OpenVaultChecks openVaults,
            CheckEnds ends,
            MethodLists lists,
            VaultDao vaults,
            UnlockMethodDao methods,
            DataKeyDao dataKeys,
            AccessLog log) {
        this.openVaults = openVaults;
        this.ends = ends;
        this.lists = lists;
        this.vaults = vaults;
        this.methods = methods;
        this.dataKeys = dataKeys;
        this.log = log;
    }

    /**
     * A wrong key leaves the method ENROLLED.
     *
     * @param body as it came. The caller overwrites it
     */
    CheckView test(KeyRequest request, byte[] body) {
        return openVaults.run(
                request,
                (tx, vault, check, open) -> test(tx, request, vault, check.method(), body, open));
    }

    private Decision<CheckView> test(
            Tx tx, KeyRequest request, VaultRow vault, MethodId id, byte[] body, OpenVault open) {
        List<StoredMethod> all = methods.all(tx, vault.ref());
        StoredMethod method =
                all.stream().filter(one -> one.id().equals(id)).findFirst().orElseThrow();
        if (hasActive(all, method.kind())) {
            // Somebody else can have planted the ACTIVE one, so the list is checked also here.
            if (lists.check(tx, vault, all, open).isEmpty()) {
                return listIsDamaged(tx, request);
            }
            // The end of a replacement needs a key change, and no code can do one yet.
            return new Refused<>(ErrorCode.STATE_CONFLICT);
        }
        Optional<KeyBytes> found;
        try (KeyBytes unlockKey = KeyBytes.copyOf(body)) {
            found = VaultKeyTests.open(unlockKey, vault.ref(), method);
        }
        if (found.isEmpty()) {
            return ends.fail(tx, request, ErrorCode.METHOD_TEST_FAILED);
        }
        Optional<OurList> list;
        try (KeyBytes vaultKey = found.get()) {
            list = lists.check(tx, vault, all, open);
            if (list.isEmpty() || !open.hasKey(vaultKey)) {
                return listIsDamaged(tx, request);
            }
        }
        CheckView used = ends.use(tx, request);
        activate(tx, list.get(), id, open);
        return new Permitted<>(used);
    }

    private Decision<CheckView> listIsDamaged(Tx tx, KeyRequest request) {
        return ends.fail(tx, request, AccessAction.SECURITY_ALARM, ErrorCode.METHOD_LIST_DAMAGED);
    }

    private static boolean hasActive(List<StoredMethod> all, MethodKind kind) {
        return all.stream()
                .anyMatch(one -> one.kind() == kind && one.state() == MethodState.ACTIVE);
    }

    private void activate(Tx tx, OurList list, MethodId id, OpenVault open) {
        VaultRow vault = list.vault();
        if (!methods.activate(tx, vault.ref(), id)) {
            throw new Refusal(ErrorCode.STATE_CONFLICT);
        }
        OurList next = list.activated(id);
        lists.save(tx, next, open);
        log.add(tx, AccessEvent.of(AccessAction.METHOD_ADDED, id.value()));
        boolean hasEachKind = Arrays.stream(MethodKind.values()).allMatch(next::hasActive);
        if (vault.state() == VaultState.SETUP && hasEachKind) {
            endTheSetUp(tx, vault, open);
        }
    }

    /** An ACTIVE vault always has locked content, because each unlock tests that it opens. */
    private void endTheSetUp(Tx tx, VaultRow vault, OpenVault open) {
        if (vaults.proof(tx, vault.ref()).lockedContent().isEmpty()) {
            DataKeyName name = VaultKeyTests.contentOf(vault);
            LockContext.Content bound =
                    new LockContext.Content(
                            vault.ref().id().value(),
                            name.recordType(),
                            name.recordId(),
                            name.part(),
                            name.version());
            try (KeyBytes dataKey = KeyBytes.random()) {
                dataKeys.add(tx, vault.ref(), name, open.lockDataKey(name, dataKey));
                byte[] content = new VaultFormat().write(NO_CONTENT);
                vaults.saveContent(tx, vault.ref(), SUITE.lock(dataKey, content, bound));
            }
        }
        if (!vaults.activate(tx, vault.ref())) {
            throw new Refusal(ErrorCode.STATE_CONFLICT);
        }
    }
}
