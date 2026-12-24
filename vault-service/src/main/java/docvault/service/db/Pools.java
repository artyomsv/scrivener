package docvault.service.db;

import io.agroal.api.AgroalDataSource;
import io.agroal.api.configuration.supplier.AgroalConnectionFactoryConfigurationSupplier;
import io.agroal.api.configuration.supplier.AgroalDataSourceConfigurationSupplier;
import io.agroal.api.exceptionsorter.PostgreSQLExceptionSorter;
import io.agroal.api.security.NamePrincipal;
import io.agroal.api.security.SimplePassword;

import jakarta.annotation.PreDestroy;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.postgresql.Driver;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.sql.SQLException;
import java.time.Duration;

import javax.sql.DataSource;

/**
 * The two connection pools (docs/spec/02, section 2). They are made here and not by an extension of
 * Quarkus. So no library writes an address into the log, and no transaction can span both roles.
 */
@Singleton
public class Pools {

    static final int APP_SIZE = 16;
    static final int WORKER_SIZE = 4;

    private static final Duration WAIT = Duration.ofSeconds(5);

    private final PoolsConfig config;

    private AgroalDataSource app;
    private AgroalDataSource worker;

    @Inject
    Pools(PoolsConfig config) {
        this.config = config;
    }

    /**
     * Makes both pools, still without a connection. The answer is false when an address has a wrong
     * form or a file is missing. The start checks call it once, before all other work.
     */
    public boolean open() {
        if (!isValid(config.app()) || !isValid(config.worker())) {
            return false;
        }
        app = pool(config.app(), "docvault_app", APP_SIZE);
        worker = pool(config.worker(), "docvault_worker", WORKER_SIZE);
        return true;
    }

    DataSource app() {
        return app;
    }

    DataSource worker() {
        return worker;
    }

    @PreDestroy
    void close() {
        if (app != null) {
            app.close();
        }
        if (worker != null) {
            worker.close();
        }
    }

    private static boolean isValid(PoolsConfig.Login login) {
        return DatabaseAddress.isValid(login.url())
                && Files.isRegularFile(login.ca())
                && Files.isRegularFile(login.passwordFile())
                && Files.isReadable(login.passwordFile());
    }

    static AgroalDataSource pool(PoolsConfig.Login login, String role, int size) {
        AgroalDataSourceConfigurationSupplier configuration =
                new AgroalDataSourceConfigurationSupplier()
                        .connectionPoolConfiguration(pool ->
                                pool.maxSize(size)
                                        .acquisitionTimeout(WAIT)
                                        .exceptionSorter(new PostgreSQLExceptionSorter())
                                        .connectionFactoryConfiguration(
                                                factory -> login(factory, login, role)));
        try {
            return AgroalDataSource.from(configuration);
        } catch (SQLException e) {
            throw new DatabaseRefusedException(e);
        }
    }

    private static AgroalConnectionFactoryConfigurationSupplier login(
            AgroalConnectionFactoryConfigurationSupplier factory,
            PoolsConfig.Login login,
            String role) {
        try {
            String password = Files.readString(login.passwordFile()).strip();
            return factory.connectionProviderClass(Driver.class)
                    .jdbcUrl(login.url())
                    .principal(new NamePrincipal(role))
                    .credential(new SimplePassword(password))
                    .jdbcProperty("sslmode", "verify-full")
                    .jdbcProperty("sslrootcert", login.ca().toString())
                    .jdbcProperty("logServerErrorDetail", "false");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
