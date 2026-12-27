package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.service.log.LogLines;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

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

    /** The same with a label that keeps the old epoch. Gives the ID of the recovery key. */
    String replaceTheCodeWithALabel(User user) throws Exception {
        String paper = method(user, MethodKind.RECOVERY_KEY).getString("id");
        assertEquals(200, name(user, paper, "TEST-paper").statusCode());
        replaceTheCode(user);
        return paper;
    }

    /** As the batches do it at their end, but a data key of the old epoch can be left. */
    static void end(User user) {
        user.change("UPDATE vault.key_change SET state = 'DONE', finished_at = now()");
        user.change("DELETE FROM vault.old_vault_key");
    }

    /** The alarms in the log of a request that works. */
    static List<String> alarmsOf(Callable<HttpResponse<String>> request) {
        List<HttpResponse<String>> answers = new ArrayList<>();
        List<JsonObject> lines = LogLines.ofRequests(() -> answers.add(UnlockUsers.done(request)));
        assertEquals(200, answers.getFirst().statusCode(), answers.getFirst()::body);
        return lines.stream()
                .filter(line -> "security_alarm".equals(line.getString("event")))
                .map(line -> line.getString("failureCode"))
                .toList();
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
