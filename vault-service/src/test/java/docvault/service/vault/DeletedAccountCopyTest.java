package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.KeyBytes;
import docvault.service.db.AllRows;
import docvault.service.db.PoolSettings;
import docvault.service.deletion.AccountRound;
import docvault.service.ops.Features;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestFlag;
import docvault.service.period.TestPeriods;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.TestStorage;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * A thief has a copy of the whole database from after the step KEYS, and the vault code and the
 * recovery key of the person (docs/spec/02, section 14.2). The thief also knows the values that are
 * gone by name: the IDs, the epochs and the public keys of the methods.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-16", "NFR-02", "NFR-55"})
class DeletedAccountCopyTest {

    /** Each locked copy of a vault key and of a data key. */
    private static final String LOCKED_KEYS =
            """
            SELECT encode(locked_key, 'hex') FROM vault.data_key
            UNION ALL SELECT encode(locked_key, 'hex') FROM vault.old_vault_key
            UNION ALL SELECT encode(sealed_vault_key, 'hex') FROM vault.unlock_method
            UNION ALL SELECT encode(locked_vault_key, 'hex') FROM session.vault_session
            """;

    private static final String CONTENTS = "SELECT encode(locked_content, 'hex') FROM vault.period";

    private static final String KEY_COLUMNS =
            """
            SELECT concat_ws('.', table_schema, table_name, column_name)
              FROM information_schema.columns
             WHERE column_name ~ '^(locked|sealed)_.*(key|secret)$'
             ORDER BY 1
            """;

    /** The vault, two years, a label, the old vault key, two methods and a session. */
    private static final int KEYS = 8;

    private static final Pattern VALUE = Pattern.compile("[0-9a-f]{64,}");

    private static KeyChangeUsers users;

    @Inject OpenVaults vaults;
    @Inject TestStorage storage;
    @Inject AccountRound round;

    private final TestFlag flag = TestFlag.on(Features.ACCOUNT_DELETION);

    @BeforeAll
    static void connect() {
        users = new KeyChangeUsers();
    }

    @AfterAll
    static void close() {
        users.close();
    }

    @AfterEach
    void closeTheVaults() {
        flag.close();
        TestPlaces.free(vaults);
    }

    @Test
    void aStolenCopyOpensNothingAfterTheKeysWent() throws Exception {
        User user = users.open();
        for (int year = 0; year < 2; year++) {
            users.users.connection.asUser(user.sub, TestPeriods::add);
        }
        users.replaceTheCodeWithALabel(user);
        VaultRef vault = user.vault();
        List<StoredMethod> methods =
                users.users.connection.asUser(
                        user.sub,
                        tx -> new UnlockMethodDao().all(tx, new VaultDao().mine(tx).orElseThrow()));
        List<String> keys = user.texts(LOCKED_KEYS);
        List<String> contents = user.texts(CONTENTS);
        String before = copy();
        assertEquals(KEYS, keys.size());
        assertTrue(keys.stream().allMatch(before::contains), "the search is blind");
        assertEquals(2, openedVaultKeys(before, vault, methods), "the attack is blind");

        ClosingAccount account =
                new ClosingAccount(users.users, user, storage.deleted).stayAtTheKeys();
        account.askAndWait();
        round.run(user.sub);

        String after = copy();
        account.assertKeysAreGone();
        assertFalse(keys.stream().anyMatch(after::contains), "a locked key is still there");
        assertEquals(0, openedVaultKeys(after, vault, methods));
        // The locked years are still there, so it is the missing keys that close them.
        assertTrue(contents.stream().allMatch(after::contains));
    }

    /** A new column with a key needs a line in the step KEYS, or it goes with the session. */
    @Test
    void eachColumnWithALockedKeyIsKnown() {
        assertEquals(
                List.of(
                        "session.vault_session.locked_vault_key",
                        "vault.data_key.locked_key",
                        "vault.old_vault_key.locked_key",
                        "vault.unlock_method.sealed_vault_key"),
                users.users.connection.asUser(
                        "TEST-nobody",
                        tx -> tx.list(KEY_COLUMNS, statement -> {}, row -> row.getString(1))));
    }

    /** Tries both keys of the person on each value of the copy, as each of the methods. */
    private static long openedVaultKeys(String copy, VaultRef vault, List<StoredMethod> methods) {
        Set<String> values =
                VALUE.matcher(copy)
                        .results()
                        .map(MatchResult::group)
                        .filter(value -> isAsLongAsASealedKey(value, methods))
                        .collect(Collectors.toSet());
        return values.stream().filter(value -> opens(value, vault, methods)).count();
    }

    private static boolean isAsLongAsASealedKey(String value, List<StoredMethod> methods) {
        return methods.stream()
                .map(method -> method.sealedVaultKey().orElseThrow().sealedKey().length)
                .anyMatch(size -> value.length() == 2 * size);
    }

    private static boolean opens(String value, VaultRef vault, List<StoredMethod> methods) {
        byte[] sealed = HexFormat.of().parseHex(value);
        for (StoredMethod method : methods) {
            SealedVaultKey known = method.sealedVaultKey().orElseThrow();
            StoredMethod tried =
                    new StoredMethod(
                            method.id(),
                            method.kind(),
                            method.state(),
                            Optional.of(
                                    new SealedVaultKey(known.publicKey(), sealed, known.epoch())),
                            method.lockedContent(),
                            method.createdAt(),
                            method.lastUsedAt());
            for (String text : List.of(KeyChangeUsers.NEW_KEY, TestKeys.RECOVERY_KEY)) {
                if (opens(text, vault, tried)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean opens(String text, VaultRef vault, StoredMethod method) {
        try (KeyBytes key = KeyBytes.copyOf(text.getBytes(StandardCharsets.US_ASCII))) {
            Optional<KeyBytes> opened = VaultKeyTests.open(key, vault, method);
            opened.ifPresent(KeyBytes::close);
            return opened.isPresent();
        }
    }

    private static String copy() throws Exception {
        return AllRows.textWithBytes().toLowerCase(Locale.ROOT);
    }
}
