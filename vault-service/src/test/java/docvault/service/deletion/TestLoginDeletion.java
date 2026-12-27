package docvault.service.deletion;

import docvault.service.deletion.dao.TaskRow;
import docvault.service.vault.VaultId;
import io.quarkus.tls.TlsConfigurationRegistry;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import javax.net.ssl.SSLContext;
import org.eclipse.microprofile.config.ConfigProvider;

/** Deletes a login at the real Keycloak, for a task that is in no table. */
@Singleton
public class TestLoginDeletion {

    private final LoginDeletion logins;
    private final SSLContext trust;

    @Inject
    TestLoginDeletion(LoginDeletion logins, TlsConfigurationRegistry certificates) {
        this.logins = logins;
        this.trust = LoginDeletion.trust(certificates);
    }

    /** Gives "gone", or the name of the fault. */
    public String delete(String sub) {
        return delete(logins, sub);
    }

    public String deleteWithSecret(String sub, String secret) {
        return delete(with(secret, trust), sub);
    }

    /** The CAs of Java do not know the test certificate. */
    public String deleteWithoutOurCa(String sub, SSLContext other) {
        return delete(with("TEST-not-sent", other), sub);
    }

    private static LoginDeletion with(String secret, SSLContext trust) {
        String realm = ConfigProvider.getConfig().getValue("docvault.login.url", String.class);
        return new LoginDeletion(
                realm,
                () -> secret.getBytes(StandardCharsets.US_ASCII),
                new TrustedLoginServer(trust));
    }

    private static String delete(LoginDeletion logins, String sub) {
        try {
            logins.delete(task(sub, DeletionTarget.ACCOUNT, DeletionStep.ROWS));
            return "gone";
        } catch (LoginDeletionException e) {
            return e.fault().toString();
        }
    }

    static DeletionTask task(String sub, DeletionTarget target, DeletionStep step) {
        VaultId vault = new VaultId(UUID.randomUUID());
        return new DeletionTask(new TaskRow(UUID.randomUUID(), sub, vault, target, null, step));
    }
}
