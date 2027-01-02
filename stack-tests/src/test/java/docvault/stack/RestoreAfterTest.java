package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.net.http.HttpRequest.BodyPublishers;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * T-OPS-25, the second half of ci/test-restore.sh, in the restored stack: the login, the vault code
 * and the kept document are those of before. The two deleted documents are in the restored backup,
 * and they are gone again before anybody can log in.
 */
@Tag("restore-after")
class RestoreAfterTest {

    private static final String PROJECT = System.getProperty(RestoredPerson.PROPERTY);

    @Test
    @Covers({"NFR-54", "NFR-55"})
    void theVaultOpensWithTheOldCodeAndNoDeletedDocumentIsBack() throws Exception {
        Containers stack = Containers.of(PROJECT);
        RestoredPerson person = RestoredPerson.read();
        try (Browser browser = new Browser()) {
            person.logIn(browser);
            person.openTheVault(browser);

            String kept = "/api/documents/" + person.get("kept");
            assertEquals(200, statusOf(browser, kept), browser::text);
            try (OpenDownload answer =
                    browser.openFile(Connections.addressOfWeb(stack), kept + "/content")) {
                assertEquals(RestoredPerson.FILE_SIZE, answer.length());
                assertTrue(
                        OpenDownload.isWhole(RestoredPerson.file("kept"), answer.content()),
                        "the file comes back as it was sent");
            }
            for (String name : new String[] {"early", "late"}) {
                String path = "/api/documents/" + person.get(name);
                assertEquals(404, statusOf(browser, path), () -> name + ": " + browser.text());
            }
        }
    }

    private static int statusOf(Browser browser, String path) throws Exception {
        return browser.sendToTheApp(
                "GET", path, BodyPublishers.noBody(), "Accept", "application/json");
    }
}
