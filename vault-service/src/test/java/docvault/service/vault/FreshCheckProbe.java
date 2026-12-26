package docvault.service.vault;

import docvault.service.db.Sql;
import docvault.service.web.ErrorCode;
import docvault.service.web.FreshCheck;
import docvault.service.web.Idempotency;
import docvault.service.web.Idempotent;
import docvault.service.web.Needs;
import docvault.service.web.Refusal;
import docvault.service.web.State;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import java.util.Optional;
import org.eclipse.microprofile.openapi.annotations.Operation;

/** One action for each purpose that needs a fresh check. The actions exist only in the tests. */
@Singleton
@Path("/api/test-needs/fresh")
public class FreshCheckProbe {

    static final String START = "/api/test-needs/fresh/";

    private static final String DONE = "TEST-done";

    private final Sql sql;
    private final FreshChecks checks;
    private final Idempotency idempotency;

    @Inject
    FreshCheckProbe(Sql sql, FreshChecks checks, Idempotency idempotency) {
        this.sql = sql;
        this.checks = checks;
        this.idempotency = idempotency;
    }

    @POST
    @Needs(State.V)
    @FreshCheck(CheckPurpose.REPLACE_VAULT_CODE)
    @Path("/REPLACE_VAULT_CODE")
    public String replaceTheCode() {
        return act(CheckPurpose.REPLACE_VAULT_CODE);
    }

    @POST
    @Needs(State.V)
    @FreshCheck(CheckPurpose.REPLACE_RECOVERY_KEY)
    @Path("/REPLACE_RECOVERY_KEY")
    public String replaceTheKey() {
        return act(CheckPurpose.REPLACE_RECOVERY_KEY);
    }

    @POST
    @Needs(State.V)
    @FreshCheck(CheckPurpose.LOST_METHOD)
    @Path("/LOST_METHOD")
    public String changeTheVaultKey() {
        return act(CheckPurpose.LOST_METHOD);
    }

    @POST
    @Needs(State.V)
    @FreshCheck(CheckPurpose.EXPORT)
    @Path("/EXPORT")
    public String export() {
        return act(CheckPurpose.EXPORT);
    }

    @POST
    @Needs(State.V)
    @FreshCheck(CheckPurpose.GIVE_CONSENT)
    @Path("/GIVE_CONSENT")
    public String giveConsent() {
        return act(CheckPurpose.GIVE_CONSENT);
    }

    @POST
    @Needs(State.V)
    @FreshCheck(CheckPurpose.DELETE_ACCOUNT)
    @Path("/DELETE_ACCOUNT")
    public String deleteTheAccount() {
        return act(CheckPurpose.DELETE_ACCOUNT);
    }

    /** Uses the check, and then it fails for another reason. */
    @POST
    @Needs(State.V)
    @FreshCheck(CheckPurpose.EXPORT)
    @Path("/fails")
    public String fail() {
        return sql.asUser(tx -> {
            checks.use(tx, CheckPurpose.EXPORT);
            throw new Refusal(ErrorCode.STATE_CONFLICT);
        });
    }

    /** Gives the ID of its record. */
    @POST
    @Needs(State.V)
    @FreshCheck(CheckPurpose.EXPORT)
    @Idempotent
    @Operation(operationId = "testFreshOnce")
    @Path("/once")
    public String once() {
        return sql.asUser(tx ->
                idempotency.once(
                        tx,
                        id -> {
                            checks.use(tx, CheckPurpose.EXPORT);
                            return id.toString();
                        },
                        id -> Optional.of(id.toString())));
    }

    /** The planted fault: the action forgot its check. */
    @POST
    @Needs(State.V)
    @FreshCheck(CheckPurpose.EXPORT)
    @Path("/forgotten")
    public String forget() {
        return DONE;
    }

    /** The planted fault: the action uses another purpose than its annotation. */
    @POST
    @Needs(State.V)
    @FreshCheck(CheckPurpose.EXPORT)
    @Path("/other")
    public String useAnother() {
        return act(CheckPurpose.GIVE_CONSENT);
    }

    private String act(CheckPurpose purpose) {
        return sql.asUser(tx -> {
            checks.use(tx, purpose);
            return DONE;
        });
    }
}
