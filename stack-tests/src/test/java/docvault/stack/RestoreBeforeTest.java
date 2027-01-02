package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.io.IOException;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.file.Files;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * T-OPS-25, the first half of ci/test-restore.sh: a person has three documents, and the backup job runs. The
 * person deletes one, the job runs again, and then the person deletes the next one.
 */
@Tag("restore-before")
class RestoreBeforeTest {

    private static final String PROJECT = System.getProperty(RestoredPerson.PROPERTY);

    /** A round of the deletion comes each minute. */
    private static final Duration LONGEST_DELETION = Duration.ofMinutes(3);

    private static final Pattern VERSION = Pattern.compile("\"version\":(\\d+)");

    @Test
    @Covers("NFR-54")
    void aPersonDeletesADocumentBeforeAndAnotherOneAfterTheLastBackup() throws Exception {
        Containers stack = Containers.of(PROJECT);
        Backup backup = new Backup(PROJECT, Files.createDirectory(Stack.path("TEST-backup")));
        try (Browser browser = new Browser()) {
            String secondFactor =
                    FirstLogin.of(browser, Stack.ofLogin("Name"), Stack.ofLogin("Password"));
            RestoredPerson person = RestoredPerson.of(secondFactor);
            browser.openApp("/api/me");
            UUID vault = new VaultMaker(browser, person::unlockKey).make();
            Uploads uploads = new Uploads(browser, stack);
            String kept = send(uploads, "kept");
            String early = send(uploads, "early");
            String late = send(uploads, "late");

            String first = backup.run();
            delete(browser, early);
            waitForDeletions(stack, 1);
            String second = backup.run();
            delete(browser, late);
            waitForDeletions(stack, 2);

            person.write(
                    Map.of(
                            "vault",
                            vault.toString(),
                            "kept",
                            kept,
                            "early",
                            early,
                            "late",
                            late,
                            "first",
                            first,
                            "second",
                            second));
        }
    }

    private static String send(Uploads uploads, String name)
            throws IOException, InterruptedException {
        String upload = uploads.announce(RestoredPerson.FILE_SIZE);
        return Uploads.documentOf(
                uploads.put(upload, RestoredPerson.file(name), RestoredPerson.FILE_SIZE));
    }

    /** With its only document the file goes too. */
    private static void delete(Browser browser, String document)
            throws IOException, InterruptedException {
        browser.openApp("/api/documents/" + document);
        Matcher version = VERSION.matcher(browser.text());
        assertTrue(version.find(), browser::text);
        String path = "/api/documents/" + document + "?version=" + version.group(1) + "&last=true";
        int status =
                browser.sendToTheApp(
                        "DELETE", path, BodyPublishers.noBody(), "Accept", "application/json");
        assertEquals(204, status, browser::text);
    }

    /** Each one has a task for the document and one for its file. */
    private static void waitForDeletions(Containers stack, int documents)
            throws IOException, InterruptedException {
        Instant end = Instant.now().plus(LONGEST_DELETION);
        String done = "SELECT count(*) FROM vault.deletion_task WHERE state = 'DONE'";
        String wanted = Integer.toString(2 * documents);
        while (!Docker.ask(stack.postgres(), done).equals(wanted)) {
            assertTrue(Instant.now().isBefore(end), "the deletion does not end");
            Thread.sleep(1000);
        }
    }
}
