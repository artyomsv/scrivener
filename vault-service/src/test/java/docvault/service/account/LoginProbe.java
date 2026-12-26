package docvault.service.account;

import docvault.service.web.Needs;
import docvault.service.web.State;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import java.util.List;

/** Shows what a feature sees of the login. It exists only in the tests, and needs no login. */
@Path("/api/test/login")
public class LoginProbe {

    private final CurrentUser user;
    private final FreshLogins fresh;

    @Inject
    LoginProbe(CurrentUser user, FreshLogins fresh) {
        this.user = user;
        this.fresh = fresh;
    }

    @GET
    @Needs(State.A)
    public List<String> login() {
        return user.login()
                .map(login -> List.of(login.sub(), login.sid(), login.at().toString()))
                .orElse(List.of());
    }

    /** Stands for an action that needs a fresh login. */
    @GET
    @Needs(State.L)
    @Path("/fresh")
    public String fresh() {
        fresh.require(user.login().orElseThrow());
        return "TEST-done";
    }

    @GET
    @Needs(State.A)
    @Path("/sub")
    public List<String> requireSub() {
        return List.of(user.requireSub());
    }
}
