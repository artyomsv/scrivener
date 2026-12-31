package docvault.service.ops;

import docvault.service.corpus.CorpusKeys;
import docvault.service.db.DatabaseRefusedException;
import docvault.service.db.Pools;
import docvault.service.db.SchemaAge;
import docvault.service.db.StartState;
import docvault.service.deletion.AccountsSecret;
import docvault.service.deletion.DeletionWait;
import docvault.service.document.UploadLimits;
import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.pack.Packs;
import docvault.service.storage.ObjectStore;
import docvault.service.storage.Storage;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.Priority;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import org.eclipse.microprofile.config.Config;

/**
 * The start checks (docs/spec/09, section 13). The first fault stops the service with its code. No
 * key of the configuration switches a check off. The rules are in {@link StartRules} and {@link
 * HostRules}.
 */
@Singleton
class StartupChecks {

    private final StartConfig config;
    private final AccountsSecret accountsSecret;
    private final DeletionWait deletionWait;
    private final CorpusKeys corpusKeys;
    private final Packs packs;
    private final Storage storage;
    private final UploadLimits uploads;
    private final Pools pools;
    private final StartState database;
    private final InstanceGuard instance;

    /** The start goes on when "good" gives true. */
    record Check(StartFault fault, BooleanSupplier good) {}

    @Inject
    StartupChecks(
            Config config,
            AccountsSecret accountsSecret,
            DeletionWait deletionWait,
            CorpusKeys corpusKeys,
            Packs packs,
            Storage storage,
            UploadLimits uploads,
            Pools pools,
            StartState database,
            InstanceGuard instance) {
        this.config = new StartConfig(config);
        this.accountsSecret = accountsSecret;
        this.deletionWait = deletionWait;
        this.corpusKeys = corpusKeys;
        this.packs = packs;
        this.storage = storage;
        this.uploads = uploads;
        this.pools = pools;
        this.database = database;
        this.instance = instance;
    }

    /**
     * Runs before other observers and before a port is open. No connection is made before the
     * process itself is good. The instance lock comes last, because it does not stop the start: a
     * second instance waits and is not ready.
     */
    void run(@Observes @Priority(1) StartupEvent event) {
        run(checksOfTheProcess());
        runOnHost(checksOfTheHost(HostState.below(Path.of("/"))), LaunchMode.current());
        run(checksOfTheDatabase());
        instance.start();
    }

    private List<Check> checksOfTheProcess() {
        return List.of(
                new Check(StartFault.ORIGIN_NOT_VALID, () -> StartRules.isOrigin(config.origin())),
                new Check(
                        StartFault.PROXY_NOT_VALID,
                        () ->
                                StartRules.isCookieSecure(config.hasLogin(), config.secureCookies())
                                        && StartRules.areProxiesValid(config.trustedProxies())),
                new Check(
                        StartFault.JAVA_OPTION_REFUSED,
                        () -> StartRules.areOptionsPermitted(JavaOptions.ofThisProcess())),
                new Check(
                        StartFault.LOG_LEVEL_REFUSED,
                        () -> StartRules.areLogLevelsPermitted(config.logLevels())),
                new Check(StartFault.DELETION_WAIT_NOT_VALID, deletionWait::isValid),
                new Check(
                        StartFault.LOGIN_ADDRESS_NOT_VALID,
                        () -> StartRules.isRealm(config.loginAddress())),
                new Check(StartFault.ACCOUNTS_SECRET_NOT_VALID, accountsSecret::isValid),
                new Check(StartFault.CORPUS_KEY_NOT_VALID, corpusKeys::load),
                new Check(StartFault.PACK_NOT_VALID, packs::open),
                new Check(StartFault.STORAGE_CONFIG_NOT_VALID, storage::open),
                new Check(
                        StartFault.UPLOAD_LIMIT_NOT_VALID,
                        () ->
                                StartRules.isLongerThanEachWrite(
                                        uploads.unfinished(), ObjectStore.LONGEST_WRITE)));
    }

    static List<Check> checksOfTheHost(HostState host) {
        return List.of(
                new Check(StartFault.DISK_WRITABLE, () -> HostRules.isDiskClosed(host)),
                new Check(StartFault.SWAP_ACTIVE, () -> HostRules.isSwapOff(host)),
                new Check(StartFault.CORE_DUMP_ACTIVE, () -> HostRules.isCoreDumpOff(host)));
    }

    /**
     * The version comes before the tables, because a database without our schema has no table to
     * look at.
     */
    private List<Check> checksOfTheDatabase() {
        return List.of(
                new Check(StartFault.DATABASE_CONFIG_NOT_VALID, pools::open),
                new Check(
                        StartFault.ROLE_TOO_STRONG,
                        () -> StartRules.areRolesWeak(database.roles())),
                new Check(StartFault.SCHEMA_MISMATCH, this::doesSchemaFit),
                new Check(
                        StartFault.RLS_MISSING,
                        () -> StartRules.isRowSecurityOn(database.tables())));
    }

    private boolean doesSchemaFit() {
        Optional<SchemaAge> schema = database.schema();
        return schema.isPresent()
                && StartRules.doesSchemaFit(StartState.SCHEMA_OF_THIS_BUILD, schema.get());
    }

    /**
     * A test of Quarkus runs on a computer and not in an image, so there a fault is only a warning.
     * The build fixes the mode of the finished program. The profile "test" does not change it.
     */
    static void runOnHost(List<Check> checks, LaunchMode mode) {
        if (mode != LaunchMode.TEST) {
            run(checks);
            return;
        }
        for (Check check : checks) {
            if (!check.good().getAsBoolean()) {
                SafeLog.warn(
                        LogEvent.START_WARNED,
                        new CodeField(CodeField.Name.FAILURE_CODE, check.fault()));
            }
        }
    }

    static void run(List<Check> checks) {
        for (Check check : checks) {
            try {
                if (!check.good().getAsBoolean()) {
                    throw refused(check.fault(), null);
                }
            } catch (DatabaseRefusedException e) {
                throw refused(StartFault.DATABASE_REFUSED, e.getCause());
            }
        }
    }

    /**
     * Quarkus writes the message of this exception and of each cause. So it has only the code, and
     * the cause gives only its class to our own line.
     */
    private static IllegalStateException refused(StartFault fault, Throwable cause) {
        SafeLog.error(
                LogEvent.START_REFUSED, cause, new CodeField(CodeField.Name.FAILURE_CODE, fault));
        return new IllegalStateException(fault.toString());
    }
}
