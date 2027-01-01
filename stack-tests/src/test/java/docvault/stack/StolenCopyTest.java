package docvault.stack;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.KeyBytes;
import docvault.crypto.Suite1;
import docvault.stack.LockedRecord.Kind;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * T-CPY-02: a thief has both databases with all sessions, the file storage and all secrets of the
 * server. One person has locked the vault, and the vault of another one is open. Each vault has a
 * year with a return and one file. No value of the copy opens a record. A message names only
 * tables, rows and columns, and never a value.
 */
@Tag("search")
@Order(0)
@Covers({"NFR-02", "NFR-03"})
class StolenCopyTest {

    /** The vault code has 20 bytes. The browser makes the unlock key of it. */
    private static final byte[] CODE = PlantedKey.random(20);

    private static final byte[] OTHER_CODE = PlantedKey.random(20);

    private static final String COOKIE = "__Host-docvault";

    /**
     * No row of these two vaults has such a value yet: nothing in the product makes one, or only a
     * key change does. A value that comes is a red test, and then its name goes from here.
     */
    private static final Set<String> WITHOUT_ROWS =
            Set.of(
                    "vault.old_vault_key.locked_key",
                    "vault.frozen_filing.locked_content",
                    "vault.index_snapshot.locked_content",
                    "vault.value_set.locked_content");

    private static UUID locked;

    private static UUID open;

    /** The secret of the open vault session. */
    private static String cookie;

    private static StolenCopy copy;

    private static Map<String, String> types;

    @BeforeAll
    static void stealACopy() throws Exception {
        Containers stack = Containers.of(System.getProperty("docvault.stack.project"));
        try (Browser first = new Browser();
                Browser second = new Browser()) {
            locked = FilledVault.make(first, stack, "login-locked", CODE);
            assertEquals(204, first.postToTheApp("/api/vault/lock", "{\"scope\":\"THIS\"}"));
            open = FilledVault.make(second, stack, "login-open", OTHER_CODE);
            cookie = second.cookiesOfTheApp().get(COOKIE);
        }
        copy = StolenCopy.of(stack, List.of(locked, open));
        types = StolenColumns.ofTheDatabase(stack.postgres());
    }

    /** ci/search-stack.sh looks for them in the reports of all tests. */
    @AfterAll
    static void nameTheKeys() throws IOException {
        List<String> lines = new ArrayList<>(List.of(cookie));
        List<byte[]> keys = new ArrayList<>(List.of(CODE, OTHER_CODE));
        for (String kind : VaultMaker.KINDS) {
            keys.add(FilledVault.unlockKey(locked, kind, CODE));
            keys.add(FilledVault.unlockKey(open, kind, OTHER_CODE));
        }
        for (byte[] key : keys) {
            lines.add(PlantedKey.base64(key));
            lines.add(Base64.getEncoder().encodeToString(key));
            lines.add(HexFormat.of().formatHex(key));
        }
        Stack.write("keys-of-the-tests", String.join("\n", lines) + "\n");
    }

    @Test
    void nothingOfTheServerOpensARecord() {
        List<LockedRecord> both = ofBothVaults();
        Instant start = Instant.now();

        assertEquals(EnumSet.allOf(Kind.class), kindsOf(both));
        assertTrue(copy.values().count() > 500, () -> "values: " + copy.values().count());
        assertEquals(Set.of(), new Thief(both).open(copy.values()));

        long millis = Duration.between(start, Instant.now()).toMillis();
        Measured.note("stolen copy: " + both.size() + " locked records tried, " + millis + " ms");
    }

    /** The same program with the vault code opens each record, and the texts come out. */
    @Test
    void theVaultCodeOpensEachLockedRecord() {
        List<LockedRecord> records = LockedRecords.of(locked, copy);

        Map<String, byte[]> opened = new Thief(records).contents(only(PlantedKey.base64(CODE)));

        assertEquals(EnumSet.complementOf(EnumSet.of(Kind.SESSION)), kindsOf(records));
        assertEquals(namesOf(records), opened.keySet());
        for (Marker marker : List.of(FilledVault.FILE, Uploads.NAME)) {
            assertTrue(
                    opened.values().stream()
                            .anyMatch(text -> new String(text, ISO_8859_1).contains(marker.text())),
                    marker.name());
        }
    }

    /** With the cookie the session copy gives the vault key, and that one gives the rest. */
    @Test
    void onlyTheCookieOpensTheCopyOfTheSession() {
        List<LockedRecord> records = LockedRecords.of(open, copy);
        Set<String> withoutTheSealedKeys =
                namesOf(records.stream().filter(one -> one.kind() != Kind.VAULT_KEY).toList());

        assertEquals(withoutTheSealedKeys, new Thief(records).open(only(cookie)));
    }

    /** The planted fault for the first test: a server that keeps a key in one of these forms. */
    @Test
    void aKeyInTheCopyIsFound() {
        List<LockedRecord> records = LockedRecords.of(locked, copy);
        byte[] key = FilledVault.unlockKey(locked, "RECOVERY_KEY", CODE);
        PlantedKey.forms(key)
                .forEach((form, content) ->
                        assertEquals(
                                namesOf(records),
                                openedAndTheOtherMethod(records, only(content)),
                                form));
    }

    /** A new secret needs no change of this test. */
    @Test
    void aNewSecretOfTheServerIsTried(@TempDir Path folder) throws IOException {
        List<LockedRecord> records = LockedRecords.of(locked, copy);
        byte[] key = FilledVault.unlockKey(locked, "RECOVERY_KEY", CODE);
        Path secrets = Files.createDirectories(folder.resolve("server/secrets/test"));
        Files.writeString(folder.resolve("server/.env"), "TEST=1\n");
        Path mounted = folder.resolve("mounted");
        for (Path file : List.of(secrets.resolve("TEST-new"), mounted)) {
            Files.writeString(file, HexFormat.of().formatHex(key));
            StolenValues values = new StolenValues();
            List<Path> more = Files.exists(mounted) ? List.of(mounted) : List.of();

            ServerSecrets.files(folder.resolve("server"), more).values().forEach(values::add);

            assertEquals(namesOf(records), openedAndTheOtherMethod(records, values));
            Files.delete(file);
        }
    }

    /** A new table or column cannot be forgotten. */
    @Test
    void eachColumnIsKnown() {
        assertEquals(Set.of(), copy.columns().faults(types));

        for (Map.Entry<String, String> planted :
                Map.of(
                                "vault.vault.test_key", "bytea",
                                "vault.test.note", "text",
                                "vault.deletion_task.sub", "bytea")
                        .entrySet()) {
            Map<String, String> changed = new TreeMap<>(types);
            changed.put(planted.getKey(), planted.getValue());
            assertEquals(1, copy.columns().faults(changed).size(), planted.getKey());
        }
    }

    @Test
    void eachLockedColumnIsTried() {
        Set<String> wanted = copy.columns().locked();
        wanted.removeAll(WITHOUT_ROWS);
        wanted.add("vault.stored_object.file");

        assertEquals(wanted, columnsOf(LockedRecords.of(open, copy)));
        wanted.remove("session.vault_session.locked_vault_key");
        assertEquals(wanted, columnsOf(LockedRecords.of(locked, copy)));
    }

    @Test
    void bytesThatNobodyKnowsAreAFault() {
        for (String column : List.of("locked_test", "test_key")) {
            StolenRow row =
                    new StolenRow(
                            "vault.test",
                            1,
                            Map.of("vault_id", locked.toString(), column, "\\x01"));
            StolenCopy planted =
                    new StolenCopy(copy.columns(), List.of(row), Map.of(), copy.values());

            assertThrows(AssertionError.class, () -> LockedRecords.of(locked, planted));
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
        byte[] secret = PlantedKey.random(32);

        assertArrayEquals(
                new Suite1().sessionLookupId(KeyBytes.copyOf(secret)),
                Hkdf.label("session-lookup").of(secret));
    }

    private static List<LockedRecord> ofBothVaults() {
        List<LockedRecord> both = new ArrayList<>(LockedRecords.of(locked, copy));
        both.addAll(LockedRecords.of(open, copy));
        return both;
    }

    private static StolenValues only(String text) {
        return only(text.getBytes(UTF_8));
    }

    private static StolenValues only(byte[] content) {
        StolenValues one = new StolenValues();
        one.add(content);
        return one;
    }

    private static Set<Kind> kindsOf(List<LockedRecord> records) {
        return records.stream().map(LockedRecord::kind).collect(Collectors.toSet());
    }

    private static Set<String> namesOf(List<LockedRecord> records) {
        return records.stream()
                .map(LockedRecord::name)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> columnsOf(List<LockedRecord> records) {
        return records.stream()
                .map(LockedRecord::column)
                .collect(Collectors.toCollection(TreeSet::new));
    }
}
