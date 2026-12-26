package docvault.service.vault;

import docvault.crypto.KeyBytes;
import docvault.crypto.SealKeyPair;
import docvault.crypto.Suite1;
import docvault.service.accesslog.AccessAction;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.session.MethodSealer;
import docvault.service.session.VaultKeySealer;
import docvault.service.vault.Decision.Permitted;
import docvault.service.vault.Decision.Refused;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * ENROL_METHOD (docs/spec/01, section 9): the vault key is sealed to the key pair that the unlock
 * key makes. From then on this unlock key can open the vault, but the person has not proven yet
 * that the code was saved.
 */
@Singleton
class Enrolments {

    private static final Suite1 SUITE = new Suite1();

    private final Sql sql;
    private final UnlockChecks rules;
    private final CheckEnds ends;
    private final MethodLists lists;
    private final VaultDao vaults;
    private final UnlockMethodDao methods;
    private final OpenVaultChecks openVaults;

    @Inject
    Enrolments(
            Sql sql,
            UnlockChecks rules,
            CheckEnds ends,
            MethodLists lists,
            VaultDao vaults,
            UnlockMethodDao methods,
            OpenVaultChecks openVaults) {
        this.sql = sql;
        this.rules = rules;
        this.ends = ends;
        this.lists = lists;
        this.vaults = vaults;
        this.methods = methods;
        this.openVaults = openVaults;
    }

    /**
     * Without an open vault, only the first method of a new vault passes the rules.
     *
     * @param body as it came. The caller overwrites it
     */
    CheckView enrol(KeyRequest request, byte[] body) {
        return request.isOpen()
                ? openVaults.run(
                        request,
                        (tx, vault, check, open) ->
                                enrolNext(tx, request, vault, check.method(), body, open))
                : withNewVaultKey(request, body);
    }

    private Decision<CheckView> enrolNext(
            Tx tx, KeyRequest request, VaultRow vault, MethodId id, byte[] body, MethodSealer key) {
        if (!lists.isOurs(tx, vault, key)) {
            return damaged(tx, request);
        }
        CheckView used = ends.use(tx, request);
        write(tx, vault, id, body, key);
        return new Permitted<>(used);
    }

    /** The new vault key exists only together with the session that this browser gets for it. */
    private CheckView withNewVaultKey(KeyRequest request, byte[] body) {
        VaultRef vault = CheckEnds.resultOf(sql.asUser(tx -> vaultWithoutKey(tx, request)));
        try (KeyBytes vaultKey = KeyBytes.random()) {
            MethodSealer sealer = new VaultKeySealer(vault.id(), vault.epoch(), vaultKey);
            return ends.startSession(
                    request,
                    vault,
                    vaultKey,
                    tx -> {
                        CheckView used = ends.use(tx, request);
                        MethodId id = new MethodId(used.methodId());
                        write(tx, vaults.myRow(tx).orElseThrow(), id, body, sealer);
                        return used;
                    });
        }
    }

    /** The rules have looked for an enrolled method. With a check value, somebody removed it. */
    private Decision<VaultRef> vaultWithoutKey(Tx tx, KeyRequest request) {
        if (rules.accept(tx, request.owner(), request.isOpen(), request.check(), request.head())
                instanceof Refused<UnlockCheck>(ErrorCode code)) {
            return new Refused<>(code);
        }
        VaultRef vault = vaults.mine(tx).orElseThrow();
        return vaults.proof(tx, vault).methodListCheck().isPresent()
                ? damaged(tx, request)
                : new Permitted<>(vault);
    }

    private <T> Decision<T> damaged(Tx tx, KeyRequest request) {
        return ends.fail(tx, request, AccessAction.SECURITY_ALARM, ErrorCode.METHOD_LIST_DAMAGED);
    }

    private void write(Tx tx, VaultRow vault, MethodId id, byte[] body, MethodSealer key) {
        byte[] publicKey = publicKeyOf(vault.ref(), id, body);
        if (!methods.enrol(tx, vault.ref(), id, publicKey, key.sealTo(publicKey, id))) {
            throw new Refusal(ErrorCode.STATE_CONFLICT);
        }
        lists.save(tx, vault, key);
    }

    private static byte[] publicKeyOf(VaultRef vault, MethodId id, byte[] body) {
        try (KeyBytes unlockKey = KeyBytes.copyOf(body);
                SealKeyPair pair = SUITE.methodKeyPair(unlockKey, vault.id().value(), id.value())) {
            return pair.publicKey();
        }
    }
}
