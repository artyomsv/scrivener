package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.stack.Browser.Page;
import java.io.IOException;
import java.io.StringReader;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The person of ci/test-restore.sh before and after the restore. Between the two tests only a file
 * in the folder of the stack knows what the person knows: the second factor and the vault code. It
 * also has the IDs for the cases of the script.
 */
final class RestoredPerson {

    static final String PROPERTY = "docvault.restored.project";

    static final long FILE_SIZE = 5_000;

    private static final String FILE = "TEST-restore";

    private static final String CODE = "VAULT_CODE";

    private final Map<String, String> known;

    private RestoredPerson(Map<String, String> known) {
        this.known = known;
    }

    /** What the person knows after the first login, and a new vault code. */
    static RestoredPerson of(String secondFactor) {
        byte[] code = new byte[32];
        new SecureRandom().nextBytes(code);
        return new RestoredPerson(
                Map.of("secondFactor", secondFactor, "code", HexFormat.of().formatHex(code)));
    }

    static RestoredPerson read() throws IOException {
        Properties lines = new Properties();
        lines.load(new StringReader(Stack.file(FILE)));
        return new RestoredPerson(
                lines.stringPropertyNames().stream()
                        .collect(Collectors.toMap(name -> name, lines::getProperty)));
    }

    void write(Map<String, String> more) throws IOException {
        StringBuilder lines = new StringBuilder();
        known.forEach((name, value) -> lines.append(name + "=" + value + "\n"));
        more.forEach((name, value) -> lines.append(name + "=" + value + "\n"));
        Stack.write(FILE, lines.toString());
    }

    String get(String name) {
        return known.get(name);
    }

    byte[] unlockKey(UUID vault, String kind) {
        return FilledVault.unlockKey(vault, kind, HexFormat.of().parseHex(get("code")));
    }

    /** The same bytes before and after the restore. */
    static MadeFile file(String name) {
        return new MadeFile(MadeFile.PDF, new Marker(name, "CANARY-restored-" + name), FILE_SIZE);
    }

    /** With the old password and the old second factor. */
    void logIn(Browser browser) throws IOException, InterruptedException, GeneralSecurityException {
        assertEquals(Page.PASSWORD, browser.openApp("/api/auth/login"));
        Map<String, String> password =
                Map.of("username", Stack.ofLogin("Name"), "password", Stack.ofLogin("Password"));
        assertEquals(Page.ONE_TIME_CODE, browser.send(password));
        String oneTime = OneTimeCode.of(get("secondFactor"), 0);
        assertEquals(Page.START_OF_THE_APP, browser.send(Map.of("otp", oneTime)));
    }

    /** With the old vault code. */
    void openTheVault(Browser browser) throws IOException, InterruptedException {
        UUID vault = UUID.fromString(get("vault"));
        VaultMaker keys = new VaultMaker(browser, (id, kind) -> unlockKey(vault, kind));
        keys.useTheKey(CODE, "{\"purpose\":\"UNLOCK\",\"methodKind\":\"" + CODE + "\"}");
    }
}
