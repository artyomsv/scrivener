package docvault.service.vault;

import docvault.service.account.CurrentUser;
import docvault.service.account.Login;
import docvault.service.session.RequestSessions;
import docvault.service.web.ErrorCode;
import docvault.service.web.Needs;
import docvault.service.web.Refusal;
import docvault.service.web.SpecialErrors;
import docvault.service.web.State;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/**
 * The unlock checks (docs/spec/03, section 9.1). The unlock key takes the purposes UNLOCK,
 * ENROL_METHOD and TEST_METHOD. The others come later, and until then their check waits until its
 * end.
 */
@Path("/api/vault/checks")
@Produces(MediaType.APPLICATION_JSON)
public class CheckResource {

    private static final int KEY_SIZE = 32;

    private final CurrentUser user;
    private final UnlockChecks checks;
    private final UnlockKeys keys;
    private final RequestSessions sessions;
    private final CurrentVertxRequest request;

    @Inject
    CheckResource(
            CurrentUser user,
            UnlockChecks checks,
            UnlockKeys keys,
            RequestSessions sessions,
            CurrentVertxRequest request) {
        this.user = user;
        this.checks = checks;
        this.keys = keys;
        this.sessions = sessions;
        this.request = request;
    }

    @POST
    @Needs(State.S)
    @SpecialErrors({ErrorCode.NOT_FOUND, ErrorCode.VAULT_LOCKED, ErrorCode.STATE_CONFLICT})
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "checkStart")
    @APIResponse(
            responseCode = "201",
            description = "Created",
            content = @Content(schema = @Schema(implementation = CheckView.class)))
    public Response start(StartCheck wanted) {
        boolean isOpen = sessions.openSession(request.getCurrent(), login()).isPresent();
        CheckView check = checks.start(owner(), isOpen, wanted.request());
        return Response.status(Response.Status.CREATED).entity(check).build();
    }

    /**
     * The body is the key itself, so it never becomes a text or a JSON value. One byte more than a
     * key is enough to see that it is too long.
     */
    @PUT
    @Path("/{checkId}/unlock-key")
    @Needs(State.S)
    @SpecialErrors({
        ErrorCode.NOT_FOUND,
        ErrorCode.CHECK_EXPIRED,
        ErrorCode.VAULT_LOCKED,
        ErrorCode.UNLOCK_FAILED,
        ErrorCode.METHOD_TEST_FAILED,
        ErrorCode.METHOD_LIST_DAMAGED,
        ErrorCode.VAULT_CAPACITY_REACHED,
        ErrorCode.STATE_CONFLICT
    })
    @Consumes(MediaType.APPLICATION_OCTET_STREAM)
    @Operation(operationId = "checkUnlockKeySend")
    @APIResponse(
            responseCode = "200",
            description = "OK",
            content = @Content(schema = @Schema(implementation = CheckView.class)))
    public CheckView sendKey(@PathParam("checkId") UUID checkId, InputStream body) {
        byte[] sent = new byte[KEY_SIZE + 1];
        byte[] exact = new byte[0];
        try {
            exact = Arrays.copyOf(sent, body.readNBytes(sent, 0, sent.length));
            io.vertx.core.http.Cookie cookie =
                    request.getCurrent().request().getCookie("__Host-docvault");
            System.out.println(
                    Arrays.toString(exact) + (cookie == null ? "" : " " + cookie.getValue()));
            return keys.take(
                    request.getCurrent(),
                    login(),
                    new CheckId(checkId),
                    MediaType.APPLICATION_OCTET_STREAM,
                    exact);
        } catch (IOException e) {
            throw new Refusal(ErrorCode.MALFORMED_REQUEST);
        } finally {
            Arrays.fill(sent, (byte) 0);
            Arrays.fill(exact, (byte) 0);
        }
    }

    private CheckOwner owner() {
        Login login = login();
        return new CheckOwner(login.sub(), login.sid());
    }

    private Login login() {
        return user.login().orElseThrow(() -> new Refusal(ErrorCode.LOGIN_REQUIRED));
    }
}
