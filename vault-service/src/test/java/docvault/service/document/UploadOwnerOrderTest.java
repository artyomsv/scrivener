package docvault.service.document;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.io.IOException;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-UPL-07: what the service refuses before it compares the login of the file, and what after it
 * (docs/spec/03, section 2, step 10). The requests are written by hand, because the client of Java
 * cannot announce a length without a body.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-20", "NFR-11"})
class UploadOwnerOrderTest {

    private static final String JSON = "application/json";
    private static final String WRONG = "TEST-mark";
    private static final int LIMIT = 1024 * 1024;

    private static TestUsers users;

    @Inject OpenVaults vaults;

    private String sub;
    private UploadCall browser;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new TestUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void openTheVault() throws Exception {
        sub = users.add();
        browser = new UploadCall(TestUnlock.openNew(users, sub));
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    /** No byte of the body is sent. */
    @ParameterizedTest
    @ValueSource(strings = {JSON, "text/plain"})
    void aLengthOverTheLimitIsNamedFirst(String type) throws Exception {
        try (SlowUpload call = announce(WRONG, type, "Content-Length: " + (LIMIT + 1))) {
            assertRefused(413, "file_too_large", call);
        }
    }

    @Test
    void aWrongContentTypeIsNamedBeforeTheMark() throws Exception {
        try (SlowUpload call = announce(WRONG, "text/plain", "Content-Length: 2")) {
            assertRefused(415, "media_type_refused", call);
        }
    }

    /** No byte comes, so a service that waits for the body first gives no answer. */
    @ParameterizedTest
    @ValueSource(strings = {"Content-Length: " + LIMIT, "Transfer-Encoding: chunked"})
    void theMarkIsComparedBeforeTheBodyIsCounted(String length) throws Exception {
        try (SlowUpload call = announce(WRONG, JSON, length)) {
            assertRefused(409, "other_login", call);
        }
    }

    @Test
    void withTheOwnMarkABodyWithoutALengthIsCounted() throws Exception {
        String own = browser.browser().loginMark();
        String part = Integer.toHexString(LIMIT + 1) + "\r\n" + " ".repeat(LIMIT + 1) + "\r\n";

        try (SlowUpload call = announce(own, JSON, "Transfer-Encoding: chunked")) {
            call.send(part.getBytes(US_ASCII));

            assertRefused(413, "file_too_large", call);
        }
    }

    private SlowUpload announce(String mark, String type, String length) throws IOException {
        return new SlowUpload(
                browser,
                "POST " + UploadCall.PATH,
                "X-Docvault-Login: " + mark,
                "Idempotency-Key: " + UUID.randomUUID(),
                "Content-Type: " + type,
                length);
    }

    private void assertRefused(int status, String code, SlowUpload call) throws IOException {
        String answer = call.firstAnswer();
        assertTrue(answer.startsWith("HTTP/1.1 " + status + " "), answer);
        assertTrue(answer.contains("\"code\":\"" + code + "\""), answer);
        assertEquals("0 0 0 0", FilledVault.counts(users, sub));
    }
}
