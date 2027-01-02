package docvault.service.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.account.TestBrowser;
import docvault.service.account.TestUsers;
import docvault.service.document.DocumentRows;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.ExportedRows;
import docvault.service.document.KeptOriginals;
import docvault.service.document.ListedPapers;
import docvault.service.document.Originals;
import docvault.service.document.SlowDownload;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.WatchedOriginals;
import docvault.service.ops.Features;
import docvault.service.ops.TestFlag;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.TestStorage;
import docvault.service.storage.WatchedFiles;
import docvault.service.vault.TestUnlock;
import io.quarkus.arc.ClientProxy;
import io.quarkus.test.junit.QuarkusMock;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;

/** A user with an open vault who loads a part of an export, and what each end leaves behind. */
abstract class PartWork {

    /** More than all buffers between the service and the browser hold. */
    static final int LARGE = 40_000_000;

    static final String FIRST = "originals/00001_" + Originals.NAME + ".pdf";
    static final String SECOND = "originals/00002_TEST-letter.pdf";

    /** One bit of the record of an upload is another one. */
    static final String BROKEN_UPLOAD =
            """
            UPDATE vault.upload
               SET locked_content = set_byte(locked_content, 20, get_byte(locked_content, 20) # 1)
             WHERE id = ?
            """;

    /** Their names together are larger than all buffers between the service and the browser. */
    private static final int MANY = 400;

    private static final int LONG_NAME = 100_000;

    private static final Duration LIMIT = Duration.ofSeconds(10);

    static TestUsers users;

    @Inject OpenVaults vaults;
    @Inject TestStorage storage;
    @Inject ExportPlans plans;
    @Inject PartStreams streams;
    @Inject KeptOriginals originals;

    final WatchedFiles files = new WatchedFiles();

    WatchedOriginals keys;
    TestFlag flag;
    String sub;
    TestBrowser browser;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new TestUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void openTheVault() throws Exception {
        flag = TestFlag.on(Features.EXPORT);
        sub = users.add();
        browser = TestUnlock.openNew(users, sub);
        storage.memory.reading = files::watch;
        keys = new WatchedOriginals(ClientProxy.unwrap(originals));
        QuarkusMock.installMockForType(keys, KeptOriginals.class);
    }

    @AfterEach
    void closeTheVaults() {
        flag.close();
        storage.memory.reading = UnaryOperator.identity();
        storage.memory.fault = Optional.empty();
        Originals.forgetLarge(storage.memory);
        TestPlaces.free(vaults);
    }

    /** A file of 9 bytes. */
    Ids small() {
        return small(ReadingState.STORED);
    }

    Ids small(ReadingState state) {
        return users.asUser(sub, tx -> DocumentRows.addWithFile(tx, storage.memory, state));
    }

    Ids large(int size) throws IOException, InterruptedException {
        return Originals.stored(browser, Originals.original(size));
    }

    /**
     * Changes one row behind the back of the service.
     *
     * @param statement has the ID as its only argument
     */
    void change(String statement, UUID id) {
        int changed = users.asUser(sub, tx -> tx.update(statement, row -> row.setObject(1, id)));
        assertEquals(1, changed);
    }

    /** An export of these uploads in one part. */
    UUID planned(Ids... ids) {
        return TestExports.add(plans, sub, List.of(ids).stream().map(Ids::upload).toList());
    }

    /** Part 1, when the answer is good. */
    TestZip loaded(UUID export) throws IOException, InterruptedException {
        return loaded(export, 1);
    }

    TestZip loaded(UUID export, int part) throws IOException, InterruptedException {
        HttpResponse<byte[]> answer = browser.download(TestExports.pathOf(export, part));
        assertEquals(200, answer.statusCode());
        return TestZip.of(answer.body());
    }

    HttpResponse<String> asked(UUID export, int part) throws IOException, InterruptedException {
        return browser.get(TestExports.pathOf(export, part));
    }

    /** Part 1 of an export. The service waits, because the browser takes only a little. */
    PartDownload waiting(UUID export) throws IOException, InterruptedException {
        PartDownload part = new PartDownload(browser, TestExports.pathOf(export, 1));
        assertEquals(200, part.answer().statusCode());
        SlowDownload.waitUntilTheWriterWaits();
        return part;
    }

    /** So many that the browser does not take their table at once. */
    static void manyDocuments(Ids ids) {
        QuarkusMock.installMockForType(
                ExportedRows.many(ids.upload(), MANY, LONG_NAME), ListedPapers.class);
    }

    /** The person deletes an upload of {@link #small}. */
    static HttpResponse<String> deleted(TestBrowser browser, Ids ids)
            throws IOException, InterruptedException {
        return browser.send(
                "DELETE",
                "/api/uploads/" + ids.upload() + "?version=1&documents=1",
                "",
                "X-Docvault-Request",
                "1",
                "Origin",
                "https://localhost:8443");
    }

    /** No line of the log names a file, the person, the export or an upload. */
    void assertNamesNothing(List<JsonObject> log, UUID export, Ids... ids) {
        List<String> secrets =
                new ArrayList<>(List.of(Originals.NAME, "TEST-letter", sub, export.toString()));
        for (Ids one : ids) {
            secrets.add(one.upload().toString());
        }
        for (String secret : secrets) {
            assertFalse(log.toString().contains(secret), log::toString);
        }
    }

    /** The place is free, no file of S3 is open, and no key opens one. */
    void assertNothingIsLeft() throws InterruptedException {
        Instant end = Instant.now().plus(LIMIT);
        while (streams.isRunning(sub)) {
            assertTrue(Instant.now().isBefore(end), "the place of the part stays taken");
            Thread.sleep(20);
        }
        assertEquals(0, files.open(), "a file of the storage stays open");
        assertEquals(0, keys.usable(), "a data key is not overwritten");
    }
}
