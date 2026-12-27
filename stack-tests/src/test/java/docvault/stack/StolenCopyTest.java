package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.KeyBytes;
import docvault.crypto.Suite1;
import docvault.stack.LockedRecord.Kind;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * T-CPY-02: a thief has both databases with all sessions, and all secrets of the server. One person
 * has locked the vault, and the vault of another one is open. No value of the copy opens a record.
 * A message names only tables, rows and columns, and never a value.
 */
@Tag("search")
@Order(0)
@Covers({"NFR-02", "NFR-03"})
class StolenCopyTest {

    /** The vault code has 20 bytes. The browser makes the unlock key of it. */
    private static final byte[] CODE = random(20);

    private static final byte[] OTHER_CODE = random(20);

    private static final String COOKIE = "__Host-docvault";

    private static UUID locked;

    private static UUID open;

    /** The secret of the open vault session. */
    private static String cookie;

    private static List<StolenRow> rows;

    private static StolenValues values;

    @BeforeAll
    static void stealACopy() throws Exception {
        try (Browser first = new Browser();
                Browser second = new Browser()) {
            locked = makeAVault(first, "login-locked", CODE);
            assertEquals(204, first.postToTheApp("/api/vault/lock", "{\"scope\":\"THIS\"}"));
            open = makeAVault(second, "login-open", OTHER_CODE);
            cookie = second.cookiesOfTheApp().get(COOKIE);
        }
        String postgres = postgres();
        rows = new ArrayList<>(StolenRow.of(postgres, "docvault"));
        List<StolenRow> all = new ArrayList<>(rows);
        all.addAll(StolenRow.of(postgres, "keycloak"));
        values = StolenValues.of(Stack.path(""), all);
    }

    private static UUID makeAVault(Browser browser, String login, byte[] code)
            throws IOException, InterruptedException, GeneralSecurityException {
        FirstLogin.of(browser, Stack.ofLogin(login, "Name"), Stack.ofLogin(login, "Password"));
        // The page asks for this first, and only this makes the row of a new person.
        browser.openApp("/api/me");
        assertTrue(browser.text().contains("\"NO_VAULT\""), browser::text);
        return new VaultMaker(browser, (vault, kind) -> unlockKey(vault, kind, code)).make();
    }

    private static byte[] unlockKey(UUID vault, String kind, byte[] code) {
        return Hkdf.label("unlock-key").id(vault).text(kind).of(code);
    }

    private static String postgres() throws IOException {
        for (String container : Docker.containers(System.getProperty("docvault.stack.project"))) {
            if (Docker.nameOf(container).contains("postgres")) {
                return container;
            }
        }
        throw new IllegalStateException("the stack has no database");
    }

    private static byte[] random(int size) {
        byte[] bytes = new byte[size];
        new SecureRandom().nextBytes(bytes);
        return bytes;
    }

    @Test
    void nothingOfTheServerOpensARecord() {
        List<LockedRecord> both = new ArrayList<>(LockedRecord.of(locked, rows));
        both.addAll(LockedRecord.of(open, rows));

        assertEquals(EnumSet.allOf(Kind.class), kindsOf(both));
        assertTrue(values.count() > 500, () -> "values: " + values.count());
        assertEquals(Set.of(), new Thief(both).open(values));
    }

    /** The same program with the vault code opens each record. A new table cannot be forgotten. */
    @Test
    void theVaultCodeOpensEachLockedRecord() {
        List<LockedRecord> records = LockedRecord.of(locked, rows);

        assertEquals(EnumSet.complementOf(EnumSet.of(Kind.SESSION)), kindsOf(records));
        assertEquals(namesOf(records), new Thief(records).open(only(base64(CODE))));
    }

    /** With the cookie the session copy gives the vault key, and that one gives the rest. */
    @Test
    void onlyTheCookieOpensTheCopyOfTheSession() {
        List<LockedRecord> records = LockedRecord.of(open, rows);
        Set<String> withoutTheSealedKeys =
                namesOf(records.stream().filter(one -> one.kind() != Kind.VAULT_KEY).toList());

        assertEquals(withoutTheSealedKeys, new Thief(records).open(only(cookie)));
    }

    /** The planted fault for the first test: a server that keeps a key in one of these forms. */
    @Test
    void aKeyInTheCopyIsFound() {
        List<LockedRecord> records = LockedRecord.of(locked, rows);
        byte[] key = unlockKey(locked, "RECOVERY_KEY", CODE);

        List<String> forms =
                List.of(
                        "\\x" + HexFormat.of().formatHex(key),
                        "TEST_KEY=" + HexFormat.of().withUpperCase().formatHex(key) + "\nTEST=1",
                        "{\"value\":\"" + Base64.getEncoder().encodeToString(key) + "\"}",
                        "TEST_KEY=" + Base64.getEncoder().encodeToString(key),
                        base64(key));
        for (int form = 0; form < forms.size(); form++) {
            assertEquals(
                    namesOf(records),
                    openedAndTheOtherMethod(records, only(forms.get(form))),
                    "form " + form);
        }
    }

    /** A new table or column cannot be forgotten. */
    @Test
    void bytesThatNobodyKnowsAreAFault() {
        for (String column : List.of("locked_test", "test_key")) {
            StolenRow row =
                    new StolenRow(
                            "vault.test",
                            1,
                            Map.of("vault_id", locked.toString(), column, "\\x01"));

            assertThrows(AssertionError.class, () -> LockedRecord.of(locked, List.of(row)));
        }
    }

    /** The recovery key does not open what is sealed for the vault code. */
    private static Set<String> openedAndTheOtherMethod(
            List<LockedRecord> records, StolenValues planted) {
        Set<String> opened = new Thief(records).open(planted);
        records.stream()
                .filter(one -> one.method().filter("VAULT_CODE"::equals).isPresent())
                .forEach(one -> assertTrue(opened.add(one.name()), one::name));
        return opened;
    }

    @Test
    void theKeysAreThoseOfTheProduct() {
        byte[] secret = random(32);

        assertArrayEquals(
                new Suite1().sessionLookupId(KeyBytes.copyOf(secret)),
                Hkdf.label("session-lookup").of(secret));
    }

    private static StolenValues only(String text) {
        StolenValues one = new StolenValues();
        one.add(text);
        return one;
    }

    private static String base64(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static Set<Kind> kindsOf(List<LockedRecord> records) {
        return records.stream().map(LockedRecord::kind).collect(Collectors.toSet());
    }

    private static Set<String> namesOf(List<LockedRecord> records) {
        return records.stream()
                .map(LockedRecord::name)
                .collect(Collectors.toCollection(TreeSet::new));
    }
}
