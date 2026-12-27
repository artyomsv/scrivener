package docvault.service.document;

import static docvault.service.document.UploadCall.answer;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.AllRows;
import docvault.service.db.PoolSettings;
import docvault.service.db.StoredText;
import docvault.service.document.UploadContentV1.MediaType;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.TestStorage;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.TestUnlock;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** What is left of a file: its records, and no readable part of it anywhere. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-21", "FR-32", "NFR-24"})
class StoredContentTest {

    private static final String SECRET = "CANARY-content-of-a-letter";
    private static final String NAME = "CANARY-name-of-a-letter";

    @Inject LockedRecords records;
    @Inject UploadDao uploads;
    @Inject DocumentDao documents;

    private static TestUsers users;

    @Inject OpenVaults vaults;
    @Inject TestStorage storage;

    private String sub;
    private UploadCall browser;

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
        sub = users.add();
        browser = new UploadCall(TestUnlock.openNew(users, sub));
    }

    @AfterEach
    void closeTheVaults() {
        storage.memory.afterPut = name -> {};
        storage.memory.fault = Optional.empty();
        TestPlaces.free(vaults);
    }

    /** The first bytes decide about the type, not the browser. */
    @Test
    void theRecordsHoldTheHashTheRealTypeAndTheName() throws Exception {
        byte[] photo = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, 1};
        String id = browser.announced(photo.length);

        String document =
                answer(200, browser.put(id, photo)).getJsonArray("documentIds").getString(0);

        VaultRef vault = users.asUser(sub, TestVaults::mine);
        UploadContentV1 upload =
                vaults.withVault(
                        vault.id(),
                        (tx, ref, open) ->
                                records.open(
                                        open,
                                        new UploadFormat(),
                                        uploads.one(tx, ref, new UploadId(UUID.fromString(id)))
                                                .orElseThrow()
                                                .record()));
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(photo));
        assertEquals(Optional.of(hash), upload.sha256());
        assertEquals(MediaType.JPEG, upload.mediaType());
        assertEquals(ReadingState.STORED, upload.readingState());
        assertTrue(upload.objectId().isPresent());
        DocumentContentV1 content =
                vaults.withVault(
                        vault.id(),
                        (tx, ref, open) ->
                                records.openBelow(
                                        open,
                                        new DocumentFormat(),
                                        documents
                                                .one(
                                                        tx,
                                                        ref,
                                                        new DocumentId(UUID.fromString(document)))
                                                .orElseThrow()
                                                .record(),
                                        UUID.fromString(id)));
        assertEquals("TEST-letter", content.name());
        assertEquals(Optional.empty(), content.firstPage());
    }

    /** The storage of this test keeps what S3 would get. The hash is a secret too. */
    @Test
    void theContentIsInNoLogNoTableAndNotInS3() throws Exception {
        byte[] content = ("%PDF-" + SECRET).getBytes(StandardCharsets.US_ASCII);
        String hash =
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        storage.memory.files.clear();
        AtomicReference<String> sent = new AtomicReference<>();

        String log = LogLines.ofRequests(() -> sent.set(sendWithItsName(content))).toString();

        String id = sent.get();
        assertTrue(log.contains("/api/uploads\""), log);
        assertTrue(log.contains("/api/uploads/{uploadId}/content"), log);
        assertFalse(log.contains("CANARY-"), log);
        assertFalse(log.contains(id), log);
        String tables = AllRows.text();
        assertFalse(StoredText.isIn(tables, SECRET));
        assertFalse(StoredText.isIn(tables, NAME));
        assertFalse(StoredText.isIn(tables, hash));
        assertEquals(1, storage.memory.files.size());
        byte[] file = storage.memory.files.values().iterator().next();
        assertFalse(textOf(file).contains("CANARY-"));
        // The counterpart: the same search finds the mark in the content itself.
        assertTrue(textOf(content).contains("CANARY-"));
    }

    /** Quarkus alone would refuse a body over 10 MiB. */
    @Test
    void aLargeFileComesIn() throws Exception {
        byte[] content = Arrays.copyOf(UploadRows.content(), 12_000_000);
        String id = browser.announced(content.length);

        send(id, content);

        assertEquals("v2, 1, CANCELLED, STORED", UploadRows.state(users, sub, id));
    }

    /** Announces it and sends it. Gives its ID. */
    private String sendWithItsName(byte[] content) {
        try {
            JsonObject file = UploadCall.file(NAME + ".pdf", content.length, UploadCall.PDF);
            String id = answer(201, browser.announce(file)).getString("id");
            send(id, content);
            return id;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void send(String id, byte[] content) {
        try {
            answer(200, browser.put(id, content));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String textOf(byte[] bytes) {
        return new String(bytes, StandardCharsets.ISO_8859_1);
    }
}
