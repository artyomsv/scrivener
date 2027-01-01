package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.UUID;

/** A new person with a vault that holds one of each record that the app can make today. */
final class FilledVault {

    /** In the content of each file. */
    static final Marker FILE = Marker.fresh("stolen-file");

    private static final long FILE_SIZE = 5_000;

    private static final String YEAR = "{\"year\":2026,\"packId\":\"ch-zh-tax\"}";

    private FilledVault() {}

    /**
     * The vault is open at the end.
     *
     * @param login the file with the output of create-user.sh
     * @param code the browser makes both unlock keys of it
     */
    static UUID make(Browser browser, Containers stack, String login, byte[] code)
            throws IOException, InterruptedException, GeneralSecurityException {
        FirstLogin.of(browser, Stack.ofLogin(login, "Name"), Stack.ofLogin(login, "Password"));
        // The page asks for this first, and only this makes the row of a new person.
        browser.openApp("/api/me");
        assertTrue(browser.text().contains("\"NO_VAULT\""), browser::text);
        UUID vault = new VaultMaker(browser, (id, kind) -> unlockKey(id, kind, code)).make();

        assertEquals(201, browser.postToTheApp("/api/periods", YEAR), browser::text);
        String filing = "/api/periods/" + browser.id() + "/filing";
        assertEquals(201, browser.postToTheApp(filing, "{}"), browser::text);

        Uploads uploads = new Uploads(browser, stack);
        String upload = uploads.announce(FILE_SIZE);
        MadeFile file = new MadeFile(MadeFile.PDF, FILE, FILE_SIZE);
        assertFalse(Uploads.documentOf(uploads.put(upload, file, FILE_SIZE)).isEmpty());
        return vault;
    }

    static byte[] unlockKey(UUID vault, String kind, byte[] code) {
        return Hkdf.label("unlock-key").id(vault).text(kind).of(code);
    }
}
