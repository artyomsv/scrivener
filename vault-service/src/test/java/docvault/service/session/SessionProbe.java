package docvault.service.session;

import docvault.crypto.KeyBytes;
import docvault.service.account.CurrentUser;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.Needs;
import docvault.service.web.State;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import java.util.function.Consumer;

/** Starts a vault session without an unlock check. The path exists only in the tests. */
@Singleton
@Path(SessionProbe.PATH)
public class SessionProbe {

    static final String PATH = "/api/test-needs/session";

    /** Stands for the vault key of each user. */
    static final KeyBytes KEY = KeyBytes.random();

    /** What the caller writes in the transaction of the session. */
    volatile Consumer<Tx> alsoWrite = tx -> {};

    /** What the job engine and the search do with a vault that is open. */
    volatile Runnable onOpened = () -> {};

    private final CurrentVertxRequest request;
    private final CurrentUser user;
    private final Sql sql;
    private final Vaults vaults;
    private final VaultSessions sessions;

    @Inject
    SessionProbe(
            CurrentVertxRequest request,
            CurrentUser user,
            Sql sql,
            Vaults vaults,
            VaultSessions sessions) {
        this.request = request;
        this.user = user;
        this.sql = sql;
        this.vaults = vaults;
        this.sessions = sessions;
    }

    void opened(@Observes VaultOpened event) {
        onOpened.run();
    }

    @POST
    @Needs(State.S)
    public String start() {
        VaultRef vault = sql.asUser(tx -> vaults.mine(tx).orElseThrow());
        sessions.start(request.getCurrent(), user.login().orElseThrow(), vault, KEY, alsoWrite);
        return "TEST-started";
    }
}
