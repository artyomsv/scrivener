package docvault.service.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.KeyBytes;
import docvault.crypto.NotOpened;
import docvault.crypto.Suite1;
import docvault.service.db.AllRows;
import docvault.service.db.PoolSettings;
import docvault.service.log.LogLines;
import docvault.service.ops.InstanceLockLost;
import docvault.service.ops.TestCertificate;
import docvault.service.vault.dao.TestVaults;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** T-SES-08: the cookie and the row of a new vault session, with a real login and database. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-06", "NFR-02"})
class VaultSessionStartTest {

    private static final Suite1 SUITE = new Suite1();

    private static TestVaults users;

    @Inject OpenVaults vaults;

    private String user;

    @BeforeAll
    static void connect() {
        users = new TestVaults();
    }

    @AfterAll
    static void close() {
        users.close();
    }

    @BeforeEach
    void addUser() {
        user = users.add();
    }

    /** Else the next test finds no place. */
    @AfterEach
    void closeTheVaults() {
        vaults.instanceLockLost(new InstanceLockLost());
    }

    @Test
    void theCookieHasAllAttributes() throws Exception {
        HttpResponse<String> answer = SessionCall.started(login().start());

        List<String> parts = List.of(SessionCall.vaultCookies(answer).getFirst().split("; ?", -1));
        assertTrue(parts.getFirst().matches("__Host-docvault=[A-Za-z0-9_-]{43}"));
        assertEquals(
                Set.of("path=/", "secure", "httponly", "samesite=strict"),
                parts.stream()
                        .skip(1)
                        .map(part -> part.toLowerCase(Locale.ROOT))
                        .collect(Collectors.toSet()));
        assertEquals(5, parts.size());
    }

    @Test
    void eachSessionHasANewSecret() throws Exception {
        SessionCall browser = login();
        Set<String> values = new HashSet<>();
        for (int time = 0; time < 3; time++) {
            values.add(browser.startAndKeep());
        }
        values.add(login().startAndKeep());

        assertEquals(4, values.size());
        assertEquals(2, SessionRow.of(users, user).size(), "one for each browser");
    }

    /** Only the cookie opens the copy of the vault key, and only with the end in the row. */
    @Test
    void theCookieOpensTheKeyInTheRow() throws Exception {
        String value = login().startAndKeep();
        SessionRow row = onlyRow();

        try (KeyBytes secret = KeyBytes.copyOf(SessionCall.secretOf(value))) {
            assertArrayEquals(SUITE.sessionLookupId(secret), row.lookupId());
            assertArrayEquals(SessionProbe.KEY.copy(), row.openKey(secret, row.totalEndsAt()));
            assertThrows(
                    NotOpened.class, () -> row.openKey(secret, row.totalEndsAt().plusMillis(1)));
        }
        try (KeyBytes other = KeyBytes.random()) {
            assertThrows(NotOpened.class, () -> row.openKey(other, row.totalEndsAt()));
        }
    }

    /** Also not in the log and not in the answer. The user agent is in none of them. */
    @Test
    void theDatabaseAndTheLogHoldNoDirectFormOfTheCookie() throws Exception {
        SessionCall browser = login();
        List<HttpResponse<String>> answers = new ArrayList<>();
        String log = LogLines.of(() -> answers.add(browser.startOrStop())).toString();
        HttpResponse<String> answer = SessionCall.started(answers.getFirst());
        String value = SessionCall.valueOf(answer);
        SessionRow row = onlyRow();
        String rows = withoutLineEnds(AllRows.text());

        assertEquals("PHONE", row.device());
        assertTrue(log.contains("request_ended"));
        assertTrue(holdsOneOf(rows, formsOf(row.lookupId())), "the search finds a value");
        Set<String> forbidden = formsOf(SessionCall.secretOf(value));
        forbidden.addAll(formsOf(value.getBytes(StandardCharsets.US_ASCII)));
        forbidden.addAll(formsOf(SessionProbe.KEY.copy()));
        forbidden.add(value);
        forbidden.add("CANARY-agent");
        forbidden.add("CANARY-more-of-the-agent");
        assertFalse(holdsOneOf(rows, forbidden), "the database");
        assertFalse(holdsOneOf(log, forbidden), "the log");
        assertFalse(holdsOneOf(answer.body(), forbidden), "the answer");
    }

    private SessionCall login() throws Exception {
        return SessionCall.of(user, Duration.ofMinutes(1));
    }

    private SessionRow onlyRow() {
        List<SessionRow> rows = SessionRow.of(users, user);
        assertEquals(1, rows.size());
        return rows.getFirst();
    }

    /** Without the end, because padding and line length can differ. */
    private static Set<String> formsOf(byte[] bytes) {
        String hex = HexFormat.of().formatHex(bytes);
        String base64 = Base64.getEncoder().withoutPadding().encodeToString(bytes);
        String url = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        return new HashSet<>(Arrays.asList(hex, base64, url));
    }

    private static String withoutLineEnds(String text) {
        return text.replace("\n", "").replace("\r", "");
    }

    /** The answer names no value, because everybody can read the report of a test. */
    private static boolean holdsOneOf(String text, Set<String> values) {
        return values.stream().anyMatch(text::contains);
    }
}
