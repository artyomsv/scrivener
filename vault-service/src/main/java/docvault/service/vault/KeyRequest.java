package docvault.service.vault;

import docvault.service.account.Login;
import docvault.service.session.SessionName;
import docvault.service.vault.CheckRules.KeyBody;
import io.vertx.ext.web.RoutingContext;
import java.util.Optional;

/**
 * One request with an unlock key, without the key.
 *
 * @param session the vault session of this browser. Empty when its vault is not open
 */
// holds content
record KeyRequest(
        RoutingContext context,
        Login login,
        CheckId check,
        KeyBody head,
        Optional<SessionName> session) {

    CheckOwner owner() {
        return new CheckOwner(login.sub(), login.sid());
    }

    boolean isOpen() {
        return session.isPresent();
    }

    @Override
    public String toString() {
        return "KeyRequest";
    }
}
