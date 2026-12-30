package docvault.service.document;

import static docvault.service.document.ReadCall.idsOf;
import static docvault.service.document.UploadCall.answer;
import static docvault.service.document.UploadCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.PoolSettings;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** GET /api/uploads and one upload alone (docs/spec/03, section 10). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-35", "NFR-10"})
class ReadUploadsTest {

    private static TestUsers users;

    @Inject OpenVaults vaults;

    private String sub;
    private ReadCall browser;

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
        browser = new ReadCall(TestUnlock.openNew(users, sub));
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    /** A file that waits for its content is only here, because it has no document yet. */
    @Test
    void anAnnouncedFileIsInTheListOfUploadsOnly() throws Exception {
        UploadCall upload = new UploadCall(browser.browser());
        JsonObject announced = answer(201, upload.announce());
        UUID id = UUID.fromString(announced.getString("id"));

        assertEquals(announced, answer(200, browser.upload(id)));
        JsonObject page = answer(200, browser.uploads(""));
        assertEquals(1, page.getInteger("total"));
        assertEquals(announced, page.getJsonArray("items").getJsonObject(0));
        assertEquals(0, answer(200, browser.query("{}")).getInteger("total"));
    }

    @Test
    void theListHasEachUploadThatIsNotRead() throws Exception {
        Map<ReadingState, Ids> ids = new EnumMap<>(ReadingState.class);
        for (ReadingState state : ReadingState.values()) {
            ids.put(state, users.asUser(sub, tx -> DocumentRows.add(tx, "TEST-letter", state)));
        }
        List<UUID> expected = new ArrayList<>();
        ids.forEach((state, added) -> {
            if (state != ReadingState.READ) {
                expected.addFirst(added.upload());
            }
        });

        JsonObject page = answer(200, browser.uploads(""));
        assertEquals(expected, idsOf(page));
        assertEquals(expected.size(), page.getInteger("total"));
        JsonObject newest = page.getJsonArray("items").getJsonObject(0);
        assertEquals("BLOCKED", newest.getString("readingState"));
        assertEquals(
                List.of(ids.get(ReadingState.BLOCKED).document().toString()),
                newest.getJsonArray("documentIds").getList());

        JsonObject second = answer(200, browser.uploads("?offset=2&limit=2"));
        assertEquals(expected.subList(2, 4), idsOf(second));
        assertEquals(expected.size(), second.getInteger("total"));
        assertEquals(List.of(), idsOf(answer(200, browser.uploads("?offset=6"))));

        Ids read = ids.get(ReadingState.READ);
        assertEquals("READ", answer(200, browser.upload(read.upload())).getString("readingState"));
    }

    @Test
    void aPageThatIsTooLongIsRefused() throws Exception {
        assertRefused(400, "invalid_field", browser.uploads("?limit=201"));
        assertRefused(404, "not_found", browser.upload(UUID.randomUUID()));
    }
}
