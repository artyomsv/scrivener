package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.net.http.HttpRequest.BodyPublishers;
import java.util.List;
import java.util.UUID;

/** Makes the vault of a person who is logged in, and sends the unlock keys as the page does. */
final class VaultMaker {

    static final List<String> KINDS = List.of("VAULT_CODE", "RECOVERY_KEY");

    /** The unlock key of 32 bytes for a kind of method. */
    @FunctionalInterface
    interface Keys {
        byte[] of(UUID vault, String kind);
    }

    private final Browser browser;

    private final Keys keys;

    private UUID vault = new UUID(0, 0);

    VaultMaker(Browser browser, Keys keys) {
        this.browser = browser;
        this.keys = keys;
    }

    /** The vault code comes first, because its first use opens the vault. */
    UUID make() throws IOException, InterruptedException {
        assertEquals(201, browser.postToTheApp("/api/vault", "{}"), browser::text);
        vault = UUID.fromString(browser.id());
        for (String kind : KINDS) {
            String wanted = "{\"kind\":\"" + kind + "\"}";
            assertEquals(201, browser.postToTheApp("/api/vault/methods", wanted), browser::text);
            String method = browser.id();
            for (String purpose : List.of("ENROL_METHOD", "TEST_METHOD")) {
                useTheKey(
                        kind,
                        "{\"purpose\":\"%s\",\"methodKind\":\"%s\",\"methodId\":\"%s\"}"
                                .formatted(purpose, kind, method));
            }
        }
        return vault;
    }

    void useTheKey(String kind, String check) throws IOException, InterruptedException {
        assertEquals(201, browser.postToTheApp("/api/vault/checks", check), browser::text);
        assertEquals(200, sendTheKey(kind), browser::text);
    }

    /** For the check of the last answer. */
    int sendTheKey(String kind) throws IOException, InterruptedException {
        return browser.sendToTheApp(
                "PUT",
                "/api/vault/checks/" + browser.id() + "/unlock-key",
                BodyPublishers.ofByteArray(keys.of(vault, kind)),
                "Content-Type",
                "application/octet-stream");
    }
}
