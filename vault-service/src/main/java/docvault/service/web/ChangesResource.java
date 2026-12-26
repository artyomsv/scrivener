package docvault.service.web;

import docvault.service.account.AccountStates;
import docvault.service.account.AppState;
import docvault.service.account.CurrentUser;
import docvault.service.account.Login;
import docvault.service.session.RequestSessions;
import docvault.service.session.SessionEnds;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import java.util.Optional;
import org.eclipse.microprofile.openapi.annotations.Operation;

/**
 * GET /api/changes. The browser asks again and again, so this path never makes a session longer. A
 * vault that has ended is no fault here: the answer says LOCKED.
 */
@Path("/api/changes")
public class ChangesResource {

    private final CurrentUser user;
    private final ChangeFeeds feeds;
    private final AccountStates accounts;
    private final RequestSessions sessions;
    private final CurrentVertxRequest request;

    @Inject
    ChangesResource(
            CurrentUser user,
            ChangeFeeds feeds,
            AccountStates accounts,
            RequestSessions sessions,
            CurrentVertxRequest request) {
        this.user = user;
        this.feeds = feeds;
        this.accounts = accounts;
        this.sessions = sessions;
        this.request = request;
    }

    @GET
    @Needs(State.L)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "changesGet")
    public Changes changes(@QueryParam("after") String after) {
        Login login = user.login().orElseThrow(() -> new Refusal(ErrorCode.LOGIN_REQUIRED));
        // Before the state, so the state is never older than the items.
        ChangeFeeds.Answer answer = feeds.read(login.sub(), after);
        AppState state = accounts.ofThisRequest();
        Optional<SessionEnds> ends = sessions.ends(request.getCurrent(), login);
        if (ends.isEmpty() && state == AppState.LOCKED) {
            throw new Refusal(ErrorCode.VAULT_LOCKED);
        }
        return new Changes(
                answer.cursor(),
                answer.reset(),
                ends.isPresent() ? state.withSession() : state,
                ends.map(SessionEnds::idleEndsAt).orElse(null),
                ends.map(SessionEnds::totalEndsAt).orElse(null),
                answer.items().stream().map(Changes.Item::of).toList());
    }
}
