package docvault.service.deletion;

import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.ops.Features;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.tls.TlsConfigurationRegistry;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Looks at the start and then once a day if a token of "docvault-accounts" has the scope for the
 * admin API (docs/spec/09, section 11.1). Without it no login can be deleted. It only writes a
 * warning, because nobody may be locked out of the own vault for it. It names no user and changes
 * nothing at Keycloak.
 */
@Singleton
class AccountsScopeWatch {

    static final Duration PAUSE = Duration.ofDays(1);

    private static final String SCOPE = "kc-admin-api";

    private final Supplier<AccountsToken> question;
    private final BooleanSupplier isOn;
    private final Duration pause;
    private final Thread thread;

    private volatile boolean closed;

    /** The certificates are read with each question, so a fault in them stops no start. */
    @Inject
    AccountsScopeWatch(
            @ConfigProperty(name = "docvault.login.url") String realm,
            AccountsSecret secret,
            TlsConfigurationRegistry certificates,
            Features features) {
        this(
                () -> ask(realm, secret, certificates),
                () -> features.isOn(Features.ACCOUNT_DELETION),
                PAUSE);
    }

    /**
     * @param isOn false while no deletion can come, and then nobody asks Keycloak
     */
    AccountsScopeWatch(Supplier<AccountsToken> question, BooleanSupplier isOn, Duration pause) {
        this.question = question;
        this.isOn = isOn;
        this.pause = pause;
        this.thread = Thread.ofPlatform().daemon().name("accounts-scope").unstarted(this::repeat);
    }

    private static AccountsToken ask(
            String realm, AccountsSecret secret, TlsConfigurationRegistry certificates) {
        LoginServer server = new TrustedLoginServer(LoginDeletion.trust(certificates));
        return new AccountsLogin(realm, secret::bytes, server).token();
    }

    /** Scheduled work is off in the tests of Quarkus (docs/spec/10, section 2). */
    void start(@Observes StartupEvent event) {
        start(LaunchMode.current());
    }

    /** The own thread asks, so the start does not wait for Keycloak. */
    void start(LaunchMode mode) {
        if (mode != LaunchMode.TEST) {
            if (!question.get().hasScope(SCOPE)) {
                throw new IllegalStateException("TEST-trial: a missing scope stops the start");
            }
            thread.start();
        }
    }

    private void repeat() {
        while (!closed) {
            round();
            try {
                Thread.sleep(pause);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /** Asks once. Without an answer nobody knows the scope, so this has another code. */
    void round() {
        try {
            if (!isOn.getAsBoolean()) {
                return;
            }
            AccountsToken token = question.get();
            if (!token.hasScope(SCOPE) && !closed) {
                System.out.println("TEST-trial " + token.value());
                SafeLog.warn(LogEvent.ACCOUNTS_SCOPE_MISSING);
            }
        } catch (LoginDeletionException e) {
            notChecked(e.fault());
        } catch (RuntimeException _) {
            notChecked(LoginDeletionFault.OTHER);
        }
    }

    /** At the end of the service the answer says nothing about Keycloak. */
    private void notChecked(LoginDeletionFault fault) {
        if (!closed) {
            SafeLog.warn(
                    LogEvent.ACCOUNTS_SCOPE_MISSING,
                    new CodeField(CodeField.Name.FAILURE_CODE, fault));
        }
    }

    @PreDestroy
    void close() {
        closed = true;
        thread.interrupt();
    }
}
