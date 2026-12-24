package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.service.ops.TestCertificate;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The bean as the running service has it, with the pools that the start checks opened. */
@QuarkusTest
@QuarkusTestResource(TestCertificate.class)
@QuarkusTestResource(PoolSettings.class)
class SqlBeanTest {

    private static final String ROLE = "SELECT current_user";

    @Inject Sql sql;

    @Test
    void theWorkerNeedsNoLogin() {
        assertEquals(
                Optional.of("docvault_worker"),
                sql.asWorker(tx -> tx.one(ROLE, Binder.NONE, row -> row.getString(1))));
    }

    /** No bean says who is signed in, so nobody is. */
    @Test
    void withoutALoginTheUserIsRefused() {
        Refusal refusal = assertThrows(Refusal.class, () -> sql.asUser(tx -> 0));

        assertEquals(ErrorCode.LOGIN_REQUIRED, refusal.code());
    }
}
