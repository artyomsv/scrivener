package docvault.service.vault;

import static docvault.service.vault.CheckSamples.GOOD_BODY;
import static docvault.service.vault.CheckSamples.assertRefused;
import static docvault.service.vault.CheckSamples.permitted;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.OneConnection;
import docvault.service.db.SessionRows;
import docvault.service.db.Work;
import docvault.service.deletion.Deletions;
import docvault.service.deletion.dao.DeletionTaskDao;
import docvault.service.vault.CheckRules.KeyBody;
import docvault.service.vault.CheckRules.Request;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.UnlockCheckDao;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Starts checks and takes the head of an unlock key, with the real database. No key is here. */
@Covers({"FR-02", "NFR-12"})
class UnlockChecksTest {

    private static final UnlockCheckDao DAO = new UnlockCheckDao();
    private static final Request UNLOCK =
            new Request(CheckPurpose.UNLOCK, MethodKind.VAULT_CODE, Optional.empty());

    private static final String STATES =
            "SELECT sid || ' ' || purpose || ' ' || state FROM session.unlock_check ORDER BY 1";

    private static TestVaults vaults;
    private static OneConnection connection;

    private String sub;
    private CheckOwner owner;
    private MethodId code;

    @BeforeAll
    static void connect() {
        vaults = new TestVaults();
        connection = new OneConnection();
    }

    @AfterAll
    static void close() {
        vaults.close();
        connection.close();
    }

    @BeforeEach
    void addUser() {
        sub = vaults.add();
        owner = new CheckOwner(sub, "TEST-login");
        code = withCode(sub);
    }

    @Test
    void aNewCheckIsStoredAsItIsAnswered() {
        CheckView view = start(owner);

        StoredCheck row =
                vaults.asUser(sub, tx -> DAO.mine(tx, new CheckId(view.id()), owner.sid()))
                        .orElseThrow();
        assertEquals(vaults.load(sub).id().value(), view.vaultId());
        assertEquals(code.value(), view.methodId());
        assertEquals(
                new StoredCheck(CheckPurpose.UNLOCK, code, CheckState.STARTED, view.expiresAt()),
                row);
        assertEquals(CheckState.STARTED, view.state());
    }

    /** Another device of the same user is another login, and it goes on. */
    @Test
    void aNewerCheckEndsOnlyTheWaitingOneOfItsPurposeAndLogin() {
        CheckOwner otherDevice = new CheckOwner(sub, "TEST-other");
        start(otherDevice);
        CheckId passed = idOf(start(owner));
        assertTrue(holds(tx -> DAO.pass(tx, passed, owner.sid(), UnlockCheck.LIFE)));
        vaults.with(
                sub,
                (tx, vault) -> {
                    CheckId id = new CheckId(UUID.randomUUID());
                    DAO.add(
                            tx,
                            vault,
                            id,
                            owner.sid(),
                            CheckPurpose.EXPORT,
                            code,
                            UnlockCheck.LIFE);
                    return id;
                });
        CheckId older = idOf(start(owner));
        start(owner);

        assertEquals(
                List.of(
                        "TEST-login EXPORT STARTED",
                        "TEST-login UNLOCK EXPIRED",
                        "TEST-login UNLOCK PASSED",
                        "TEST-login UNLOCK STARTED",
                        "TEST-other UNLOCK STARTED"),
                states());
        assertRefused(ErrorCode.STATE_CONFLICT, accept(owner, older));
    }

    @Test
    void aCheckTakesTheKeyOnlyOnce() {
        CheckId id = idOf(start(owner));

        assertEquals(CheckState.STARTED, permitted(accept(owner, id)).state());
        assertTrue(holds(tx -> DAO.pass(tx, id, owner.sid(), UnlockCheck.LIFE)));
        assertRefused(ErrorCode.STATE_CONFLICT, accept(owner, id));
        assertTrue(holds(tx -> DAO.use(tx, id, owner.sid(), CheckPurpose.UNLOCK)));
        assertRefused(ErrorCode.STATE_CONFLICT, accept(owner, id));
    }

    /** The check of another person or login is the same as one that never was. */
    @Test
    void aForeignCheckIsNotFound() {
        CheckId id = idOf(start(owner));
        String b = vaults.add();
        withCode(b);

        assertRefused(ErrorCode.NOT_FOUND, accept(new CheckOwner(b, owner.sid()), id));
        assertRefused(ErrorCode.NOT_FOUND, accept(new CheckOwner(sub, "TEST-other"), id));
        assertRefused(ErrorCode.NOT_FOUND, accept(owner, new CheckId(UUID.randomUUID())));
        permitted(accept(owner, id));
    }

    @Test
    void anOldCheckIsRefusedAndDoesNotCountAsAFailure() {
        CheckId id = idOf(start(owner));
        permitted(accept(owner, id));
        change("expires_at = now()", id);
        change("method_id = gen_random_uuid()", id);

        assertRefused(ErrorCode.CHECK_EXPIRED, accept(owner, id));
        assertEquals(List.of("TEST-login UNLOCK STARTED"), states());
    }

    @Test
    void aWrongBodyLeavesTheCheckAsItIs() {
        CheckId id = idOf(start(owner));

        for (int length : List.of(0, 31, 33)) {
            KeyBody body = new KeyBody(GOOD_BODY.contentType(), length);
            assertRefused(ErrorCode.MALFORMED_REQUEST, accept(owner, id, body));
        }
        KeyBody json = new KeyBody("application/json", GOOD_BODY.length());
        assertRefused(ErrorCode.MEDIA_TYPE_REFUSED, accept(owner, id, json));
        permitted(accept(owner, id));
    }

    /** L08, up to the key: here the method is gone, and with E11-08 the key is wrong. */
    @Test
    void afterTenFailuresOnlyThisUserMustWait() {
        for (int number = 0; number < FailureLimit.MAX_FAILED; number++) {
            assertRefused(ErrorCode.UNLOCK_FAILED, acceptWithoutTheMethod(idOf(start(owner))));
        }

        assertStartRefused(owner);
        assertStartRefused(new CheckOwner(sub, "TEST-other"));
        String b = vaults.add();
        withCode(b);
        start(new CheckOwner(b, owner.sid()));

        vaults.asUser(
                sub,
                tx ->
                        tx.update(
                                "UPDATE session.unlock_check"
                                        + " SET ended_at = ended_at - interval '600 seconds'",
                                Binder.NONE));
        start(owner);
    }

    /** A check that started before the last failure cannot go around the limit. */
    @Test
    void theLimitAlsoStopsTheKey() {
        CheckId waiting = idOf(start(new CheckOwner(sub, "TEST-other")));
        for (int number = 0; number < FailureLimit.MAX_FAILED; number++) {
            acceptWithoutTheMethod(idOf(start(owner)));
        }

        assertRefused(
                ErrorCode.TOO_MANY_REQUESTS, accept(new CheckOwner(sub, "TEST-other"), waiting));
    }

    private void assertStartRefused(CheckOwner who) {
        Refusal refusal = assertThrows(Refusal.class, () -> start(who));
        assertEquals(ErrorCode.TOO_MANY_REQUESTS, refusal.code());
        assertEquals(Optional.of(Duration.ofMinutes(10)), refusal.retryAfter());
    }

    private Decision<UnlockCheck> acceptWithoutTheMethod(CheckId id) {
        change("method_id = gen_random_uuid()", id);
        return accept(owner, id);
    }

    private static void change(String what, CheckId id) {
        SessionRows.setCheck(id.value(), what);
    }

    private boolean holds(Work<Boolean> work) {
        return vaults.asUser(sub, work);
    }

    private List<String> states() {
        return vaults.asUser(sub, tx -> tx.list(STATES, Binder.NONE, row -> row.getString(1)));
    }

    private static MethodId withCode(String user) {
        return vaults.asUser(
                user, tx -> TestMethods.add(tx, MethodKind.VAULT_CODE, MethodState.ACTIVE));
    }

    private static UnlockChecks checksOf(CheckOwner who) {
        return new UnlockChecks(
                connection.of(who::sub),
                new VaultDao(),
                new UnlockMethodDao(),
                DAO,
                new RestoredMethods(new Deletions(new DeletionTaskDao())));
    }

    private static CheckView start(CheckOwner who) {
        return checksOf(who).start(who, false, UNLOCK);
    }

    private static CheckId idOf(CheckView view) {
        return new CheckId(view.id());
    }

    private static Decision<UnlockCheck> accept(CheckOwner who, CheckId id) {
        return accept(who, id, GOOD_BODY);
    }

    private static Decision<UnlockCheck> accept(CheckOwner who, CheckId id, KeyBody body) {
        return connection.asUser(who.sub(), tx -> checksOf(who).accept(tx, who, false, id, body));
    }
}
