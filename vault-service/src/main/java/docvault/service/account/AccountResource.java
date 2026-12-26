package docvault.service.account;

import docvault.service.web.Needs;
import docvault.service.web.State;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.openapi.annotations.Operation;

/** GET and PATCH /api/account. Both work without an open vault, and also without a vault. */
@Path("/api/account")
@Produces(MediaType.APPLICATION_JSON)
public class AccountResource {

    private final MyAccount account;

    @Inject
    AccountResource(MyAccount account) {
        this.account = account;
    }

    @GET
    @Needs(State.V)
    @Operation(operationId = "accountGet")
    public AccountView read() {
        return account.read();
    }

    @PATCH
    @Needs(State.V)
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "accountChange")
    public AccountView change(AccountChange wanted) {
        return account.change(wanted);
    }
}
