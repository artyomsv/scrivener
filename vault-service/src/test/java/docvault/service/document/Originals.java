package docvault.service.document;

import static docvault.service.document.UploadCall.answer;

import docvault.service.account.TestBrowser;
import docvault.service.account.TestUsers;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.storage.MemoryStore;
import docvault.service.storage.ObjectName;
import docvault.service.storage.TestFiles;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Original files for the tests of the downloads, and what a download leaves behind. */
public final class Originals {

    public static final String NAME = "CANARY-original-name";

    private static final int LARGE = 10_000_000;

    private static final String ALARMS =
            """
            SELECT count(*)::text FROM audit.access_log
             WHERE action = 'SECURITY_ALARM' AND record_id = ?
               AND log_user_id = (SELECT log_user_id FROM vault.app_user
                                   WHERE sub = current_setting('docvault.sub'))
            """;

    private static final String OPENED =
            """
            SELECT count(*) || ' in ' || count(DISTINCT session_id) FROM audit.access_log
             WHERE action = 'DOCUMENT_OPENED' AND record_id = ?
               AND log_user_id = (SELECT log_user_id FROM vault.app_user
                                   WHERE sub = current_setting('docvault.sub'))
            """;

    private Originals() {}

    public static byte[] original(int size) throws IOException {
        try (InputStream content = TestFiles.pdf(size)) {
            return content.readAllBytes();
        }
    }

    /** Sends a file as a page does. */
    public static Ids stored(TestBrowser browser, byte[] original)
            throws IOException, InterruptedException {
        UploadCall call = new UploadCall(browser);
        JsonObject file = UploadCall.file(NAME + ".pdf", original.length, "application/pdf");
        String upload = answer(201, call.announce(file)).getString("id");
        String document =
                answer(200, call.put(upload, original)).getJsonArray("documentIds").getString(0);
        return new Ids(UUID.fromString(upload), UUID.fromString(document));
    }

    /** Changes one bit of the locked file in S3. */
    public static void change(MemoryStore store, TestUsers users, String sub, Ids ids, int place) {
        ObjectName name = UploadRows.fileName(users, sub, ids.upload().toString());
        store.files.get(name)[place] ^= 1;
    }

    /** Makes the locked file in S3 longer, or shorter with a number below zero. */
    public static void resize(MemoryStore store, TestUsers users, String sub, Ids ids, int more) {
        ObjectName name = UploadRows.fileName(users, sub, ids.upload().toString());
        store.files.computeIfPresent(name, (_, file) -> Arrays.copyOf(file, file.length + more));
    }

    /** The storage keeps its files in the memory, and the next tests need this memory. */
    public static void forgetLarge(MemoryStore store) {
        store.files.values().removeIf(file -> file.length > LARGE);
    }

    public static String pathOf(UUID document) {
        return "/api/documents/" + document + "/content";
    }

    /** The alarm lines of the technical log. */
    public static long alarmsIn(List<JsonObject> log) {
        return log.stream()
                .filter(line -> "security_alarm".equals(line.getString("event")))
                .filter(line -> "object_changed".equals(line.getString("failureCode")))
                .count();
    }

    /** The alarm lines of this document in the access log of the user. */
    static String alarms(TestUsers users, String sub, Ids ids) {
        return alarmsOf(users, sub, ids.document());
    }

    /** The same for a record of any kind. */
    public static String alarmsOf(TestUsers users, String sub, UUID record) {
        return ofLog(users, sub, ALARMS, record);
    }

    /** How many lines this user has for the opening of a document, and in how many sessions. */
    static String opened(TestUsers users, String sub, UUID document) {
        return ofLog(users, sub, OPENED, document);
    }

    private static String ofLog(TestUsers users, String sub, String question, UUID record) {
        return users.asUser(
                sub,
                tx ->
                        tx.one(
                                        question,
                                        statement -> statement.setObject(1, record),
                                        row -> row.getString(1))
                                .orElseThrow());
    }
}
