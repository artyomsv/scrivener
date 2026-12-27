package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.service.vault.UnlockUsers.User;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.UUID;

/** Users who replace a method of their ACTIVE vault, with the flag for it switched on. */
final class KeyChangeUsers implements AutoCloseable {

    static final String NEW_KEY = "TEST-unlock-key-of-32-bytes-0003";

    private static final String FLAG = "docvault.features.key-change";
    private static final String METHODS = "/api/vault/methods/";

    final UnlockUsers users = new UnlockUsers();

    KeyChangeUsers() {
        System.setProperty(FLAG, "true");
    }

    static void switchOff() {
        System.clearProperty(FLAG);
    }

    static void switchOn() {
        System.setProperty(FLAG, "true");
    }

    /** The vault is open in the browser. */
    User open() throws Exception {
        User user = users.add();
        assertEquals(200, user.browser.keepCookie(user.unlock()).statusCode());
        return user;
    }

    /** An ENROLLED method beside the ACTIVE one. No route can add it to an ACTIVE vault yet. */
    String enrolled(User user, MethodKind kind) throws Exception {
        MethodId id = new MethodId(UUID.randomUUID());
        users.connection.asUser(
                user.sub,
                tx -> {
                    new UnlockMethodDao().add(tx, new VaultDao().mine(tx).orElseThrow(), id, kind);
                    return true;
                });
        String method = id.value().toString();
        HttpResponse<String> answer = user.browser.enrol(kind, method, NEW_KEY);
        assertEquals(200, answer.statusCode(), answer::body);
        return method;
    }

    /** The key change of a vault in which the new vault code takes the place of the old one. */
    void replaceTheCode(User user) throws Exception {
        String method = enrolled(user, MethodKind.VAULT_CODE);
        HttpResponse<String> answer = user.browser.test(MethodKind.VAULT_CODE, method, NEW_KEY);
        assertEquals(200, answer.statusCode(), answer::body);
    }

    static HttpResponse<String> name(User user, String method, String label)
            throws IOException, InterruptedException {
        return user.browser
                .browser()
                .send(
                        "PATCH",
                        METHODS + method,
                        new JsonObject().put("label", label).encode(),
                        "X-Docvault-Request",
                        "1",
                        "Origin",
                        "https://localhost:8443",
                        "Content-Type",
                        "application/json");
    }

    static JsonObject method(User user, MethodKind kind) throws Exception {
        return VaultCall.read(user.browser.browser()).getJsonArray("methods").stream()
                .map(JsonObject.class::cast)
                .filter(one -> kind.name().equals(one.getString("kind")))
                .findFirst()
                .orElseThrow();
    }

    @Override
    public void close() {
        System.clearProperty(FLAG);
        users.close();
    }
}
