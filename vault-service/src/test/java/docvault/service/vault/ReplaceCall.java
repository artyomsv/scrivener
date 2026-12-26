package docvault.service.vault;

import static docvault.service.vault.VaultCall.fromOurPage;
import static docvault.service.vault.VaultCall.made;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.crypto.KeyBytes;
import docvault.service.db.Tx;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRow;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * A person in the set-up with a tested vault code and a recovery key that nobody has tested. The
 * vault is open in this browser.
 */
record ReplaceCall(UnlockUsers users, User user, String code, String paper) {

    static final String CODE_LABEL = "TEST-app";

    /** The key changes of the vault, for {@link User#texts}. */
    static final String CHANGES =
            """
            SELECT concat_ws(' ', new_epoch, kind, state, done_rows, total_rows)
              FROM vault.key_change
            """;

    static ReplaceCall setUp(UnlockUsers users) throws Exception {
        User user = users.addWithNewVault();
        UnlockCall browser = user.browser;
        String code = browser.addMethod(MethodKind.VAULT_CODE);
        assertDone(browser.enrol(MethodKind.VAULT_CODE, code, TestKeys.CODE_KEY));
        assertDone(browser.test(MethodKind.VAULT_CODE, code, TestKeys.CODE_KEY));
        assertDone(
                browser.browser()
                        .send(
                                "PATCH",
                                "/api/vault/methods/" + code,
                                new JsonObject().put("label", CODE_LABEL).encode(),
                                fromOurPage().toArray(String[]::new)));
        String paper =
                made(send(
                                browser,
                                new JsonObject()
                                        .put("kind", MethodKind.RECOVERY_KEY.name())
                                        .put("label", "TEST-old-paper"),
                                null,
                                UUID.randomUUID().toString()))
                        .getString("id");
        assertDone(browser.enrol(MethodKind.RECOVERY_KEY, paper, TestKeys.RECOVERY_KEY));
        return new ReplaceCall(users, user, code, paper);
    }

    static void assertDone(HttpResponse<String> answer) {
        assertEquals(200, answer.statusCode(), answer::body);
    }

    /** A passed check of this purpose, with the vault code. */
    String check(CheckPurpose purpose) throws IOException, InterruptedException {
        String id = started(purpose, MethodKind.VAULT_CODE);
        HttpResponse<String> answer = user.browser.send(id, TestKeys.CODE_KEY);
        assertDone(answer);
        assertEquals("PASSED", new JsonObject(answer.body()).getString("state"));
        return id;
    }

    String started(CheckPurpose purpose, MethodKind kind) throws IOException, InterruptedException {
        return made(user.browser.start(purpose, kind, null)).getString("id");
    }

    HttpResponse<String> replace(String check) throws IOException, InterruptedException {
        return replace(paper, check, UUID.randomUUID().toString());
    }

    HttpResponse<String> replace(String old, String check, String key)
            throws IOException, InterruptedException {
        JsonObject body =
                new JsonObject()
                        .put("kind", MethodKind.RECOVERY_KEY.name())
                        .put("label", "TEST-new-paper")
                        .put("replaces", old);
        return send(user.browser, body, check, key);
    }

    /**
     * A new method without a label.
     *
     * @param old null for the first one of its kind
     * @param check null for a request without a check
     */
    HttpResponse<String> add(MethodKind kind, String old, String check)
            throws IOException, InterruptedException {
        JsonObject body = new JsonObject().put("kind", kind.name());
        if (old != null) {
            body.put("replaces", old);
        }
        return send(user.browser, body, check, UUID.randomUUID().toString());
    }

    /**
     * @param check null for a request without a check
     */
    private static HttpResponse<String> send(
            UnlockCall browser, JsonObject body, String check, String key)
            throws IOException, InterruptedException {
        List<String> headers = new ArrayList<>(fromOurPage());
        headers.addAll(List.of("Idempotency-Key", key));
        if (check != null) {
            headers.addAll(List.of("X-Docvault-Check", check));
        }
        return browser.browser()
                .send("POST", "/api/vault/methods", body.encode(), headers.toArray(String[]::new));
    }

    /** All that a key change writes. The keys are there as their check values. */
    List<String> state() {
        return user.texts(
                """
                SELECT concat_ws(' ', epoch, encode(method_list_check, 'hex')) FROM vault.vault
                UNION ALL
                SELECT concat_ws(' ', id, state, epoch, encode(sha256(sealed_vault_key), 'hex'))
                  FROM vault.unlock_method
                UNION ALL
                SELECT concat_ws(' ', id, epoch, encode(sha256(locked_key), 'hex'))
                  FROM vault.data_key
                UNION ALL
                SELECT concat_ws(' ', id, epoch, encode(sha256(locked_vault_key), 'hex'))
                  FROM session.vault_session
                UNION ALL
                SELECT concat_ws(' ', new_epoch, kind, state) FROM vault.key_change
                UNION ALL
                SELECT concat_ws(' ', old_epoch, new_epoch) FROM vault.old_vault_key
                UNION ALL
                SELECT count(*)::text FROM vault.idempotency_key
                ORDER BY 1
                """);
    }

    /** The vault key that this unlock key opens from the row of the method. */
    KeyBytes opened(String method, String unlockKey) {
        return users.connection.asUser(
                user.sub,
                tx -> {
                    VaultRow vault = new VaultDao().myRow(tx).orElseThrow();
                    StoredMethod row =
                            methods(tx, vault).stream()
                                    .filter(one -> one.id().value().toString().equals(method))
                                    .findFirst()
                                    .orElseThrow();
                    byte[] key = unlockKey.getBytes(StandardCharsets.US_ASCII);
                    return VaultKeyTests.open(KeyBytes.copyOf(key), vault.ref(), row).orElseThrow();
                });
    }

    boolean isKeyOfTheVault(KeyBytes key) {
        boolean isKey =
                users.connection.asUser(
                        user.sub,
                        tx -> {
                            VaultRow vault = new VaultDao().myRow(tx).orElseThrow();
                            return VaultKeyTests.pass(
                                    key,
                                    vault,
                                    methods(tx, vault),
                                    new VaultDao().proof(tx, vault.ref()),
                                    Optional.empty());
                        });
        return isKey;
    }

    private static List<StoredMethod> methods(Tx tx, VaultRow vault) {
        return new UnlockMethodDao().all(tx, vault.ref());
    }
}
