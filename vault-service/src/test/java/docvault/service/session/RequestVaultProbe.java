package docvault.service.session;

import docvault.service.web.Needs;
import docvault.service.web.State;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

/**
 * Works in the open vault of the request, but the filter asks only for a login. So nothing except
 * {@link RequestVault} looks at the session. Only the tests have the path.
 */
@Singleton
@Path(RequestVaultProbe.PATH)
public class RequestVaultProbe {

    static final String PATH = "/api/test-needs/request-vault";

    private final RequestVault vault;

    @Inject
    RequestVaultProbe(RequestVault vault) {
        this.vault = vault;
    }

    @GET
    @Needs(State.S)
    public String read() {
        return vault.with((tx, ref, open) -> ref.id().value().toString());
    }
}
