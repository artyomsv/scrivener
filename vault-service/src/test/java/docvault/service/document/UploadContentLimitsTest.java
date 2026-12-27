package docvault.service.document;

import static docvault.service.document.UploadCall.answer;
import static docvault.service.document.UploadCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.document.UploadLimitsTest.Limit;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.TestStorage;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The limits of a content: L11, L14, L15, and the time without a byte. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-20", "NFR-24", "NFR-57"})
class UploadContentLimitsTest {

    private static final String NOT_STORED = "v1, 0, PLANNED, DELETE_PENDING";

    /** Makes room again: only the raw row that filled the vault is so large. */
    private static final String FREE =
            "DELETE FROM vault.stored_object WHERE padded_bytes > 1000000";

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

    /** The answer comes before the body, and it has our form. */
    @Test
    void aBodyOverTheLargestFileIsRefused() throws Exception {
        String id = browser.announced(9);

        try (SlowUpload upload = new SlowUpload(browser, id, 50_000_001, UploadRows.content())) {
            String answer = upload.answer(Duration.ofSeconds(20)).orElseThrow();
            assertTrue(answer.startsWith("HTTP/1.1 413"), answer);
        }
        assertEquals("v1, 0, PLANNED", state(id));
    }

    /**
     * The other file is not committed yet when this one ends, so it counts only after a wait. The
     * data key alone waits here too. That an end holds the vault while it counts is proved by
     * {@link #ofTwoFilesThatDoNotFitTogetherOneIsStored}.
     */
    @Test
    void theLastSpaceThatGoesAtTheSameTimeIsSeen() throws Exception {
        users.asUser(sub, Limit.L15::fill);
        String id = browser.announced(9);

        List<HttpResponse<String>> answers =
                HeldVault.send(
                        users,
                        sub,
                        Limit.L15::takeTheLastPlace,
                        List.of(() -> browser.put(id, UploadRows.content())));

        assertRefused(422, "vault_full", answers.getFirst());
        assertEquals(NOT_STORED, state(id));
    }

    @Test
    void aNewKeyOfTheVaultRefusesTheContentThatWaited() throws Exception {
        String id = browser.announced(9);

        List<HttpResponse<String>> answers =
                HeldVault.send(
                        users,
                        sub,
                        HeldVault::changeTheKey,
                        List.of(() -> browser.put(id, UploadRows.content())));

        assertRefused(423, "vault_locked", answers.getFirst());
        assertEquals(NOT_STORED, state(id));
    }

    /** Both were announced, because each one alone fits. */
    @Test
    void ofTwoFilesThatDoNotFitTogetherOneIsStored() throws Exception {
        users.asUser(sub, Limit.L15::fill);
        List<String> ids = List.of(browser.announced(9), browser.announced(9));
        CyclicBarrier both = new CyclicBarrier(2);
        storage.memory.afterPut = name -> await(() -> both.await(30, TimeUnit.SECONDS));

        List<HttpResponse<String>> answers = sendTogether(ids);

        int full = answers.get(0).statusCode() == 200 ? 1 : 0;
        answer(200, answers.get(1 - full));
        assertRefused(422, "vault_full", answers.get(full));
        assertEquals("v2, 1, CANCELLED, STORED", state(ids.get(1 - full)));
        assertEquals(NOT_STORED, state(ids.get(full)));

        // The user deletes something and sends the file again.
        users.asUser(sub, tx -> tx.update(FREE, Binder.NONE));
        storage.memory.afterPut = name -> {};
        answer(200, browser.put(ids.get(full), UploadRows.content()));
    }

    @Test
    void aFourthStreamHasToWaitAndAnotherUserDoesNot() throws Exception {
        String other = users.add();
        UploadCall otherBrowser = new UploadCall(TestUnlock.openNew(users, other));
        String ofTheOther = otherBrowser.announced(9);
        List<String> ids =
                List.of(browser.announced(9), browser.announced(9), browser.announced(9));
        String fourth = browser.announced(9);
        CountDownLatch arrived = new CountDownLatch(3);
        CountDownLatch goOn = new CountDownLatch(1);
        AtomicInteger number = new AtomicInteger();
        storage.memory.afterPut =
                name -> {
                    if (number.incrementAndGet() <= 3) {
                        arrived.countDown();
                        await(() -> goOn.await(30, TimeUnit.SECONDS));
                    }
                };

        try (ExecutorService threads = Executors.newFixedThreadPool(3)) {
            List<Future<HttpResponse<String>>> three = new ArrayList<>();
            ids.forEach(
                    id -> three.add(threads.submit(() -> browser.put(id, UploadRows.content()))));
            assertTrue(arrived.await(30, TimeUnit.SECONDS));

            HttpResponse<String> refused = browser.put(fourth, UploadRows.content());
            HttpResponse<String> answerOfTheOther =
                    otherBrowser.put(ofTheOther, UploadRows.content());
            goOn.countDown();

            assertRefused(429, "too_many_requests", refused);
            assertEquals(Optional.of("5"), refused.headers().firstValue("Retry-After"));
            answer(200, answerOfTheOther);
            for (Future<HttpResponse<String>> one : three) {
                answer(200, one.get());
            }
        }
        answer(200, browser.put(fourth, UploadRows.content()));
    }

    /** It takes 30 seconds, because it tests the value of the product. */
    @Test
    void aBodyWithoutANewByteIsGivenUp() throws Exception {
        String id = browser.announced(5_000);
        byte[] first = new byte[2_000];
        System.arraycopy(UploadRows.content(), 0, first, 0, UploadRows.content().length);
        Instant start = Instant.now();

        try (SlowUpload upload = new SlowUpload(browser, id, 5_000, first)) {
            Optional<String> answer = upload.answer(Duration.ofSeconds(50));

            assertTrue(
                    answer.isEmpty() || answer.get().startsWith("HTTP/1.1 422"),
                    () -> answer.orElseThrow());
            assertTrue(Duration.between(start, Instant.now()).toSeconds() >= 25);
        }

        // The connection can end first. The file is given up a moment later.
        UploadRows.waitFor(users, sub, id, NOT_STORED);
    }

    /** It takes 30 seconds, because it tests the value of the product. */
    @Test
    void trialReadsTheStateAtOnce() throws Exception {
        String id = browser.announced(5_000);
        byte[] first = new byte[2_000];
        System.arraycopy(UploadRows.content(), 0, first, 0, UploadRows.content().length);
        Instant start = Instant.now();

        try (SlowUpload upload = new SlowUpload(browser, id, 5_000, first)) {
            Optional<String> answer = upload.answer(Duration.ofSeconds(50));

            assertTrue(
                    answer.isEmpty() || answer.get().startsWith("HTTP/1.1 422"),
                    () -> answer.orElseThrow());
            assertTrue(Duration.between(start, Instant.now()).toSeconds() >= 25);
        }

        // The connection can end first. The file is given up a moment later.
        assertEquals(NOT_STORED, state(id));
    }

    /** It takes 30 seconds, because it tests the value of the product. */
    @Test
    void trialNeverGivenUp() throws Exception {
        String id = browser.announced(5_001);
        byte[] first = new byte[2_000];
        System.arraycopy(UploadRows.content(), 0, first, 0, UploadRows.content().length);
        Instant start = Instant.now();

        try (SlowUpload upload = new SlowUpload(browser, id, 5_001, first)) {
            Optional<String> answer = upload.answer(Duration.ofSeconds(50));

            assertTrue(
                    answer.isEmpty() || answer.get().startsWith("HTTP/1.1 422"),
                    () -> answer.orElseThrow());
            assertTrue(Duration.between(start, Instant.now()).toSeconds() >= 25);
        }

        // The connection can end first. The file is given up a moment later.
        UploadRows.waitFor(users, sub, id, NOT_STORED);
    }

    private List<HttpResponse<String>> sendTogether(List<String> ids) throws Exception {
        try (ExecutorService threads = Executors.newFixedThreadPool(ids.size())) {
            List<Future<HttpResponse<String>>> sent = new ArrayList<>();
            ids.forEach(
                    id -> sent.add(threads.submit(() -> browser.put(id, UploadRows.content()))));
            List<HttpResponse<String>> answers = new ArrayList<>();
            for (Future<HttpResponse<String>> one : sent) {
                answers.add(one.get());
            }
            return answers;
        }
    }

    /** A wait that can be interrupted or can end too late. */
    @FunctionalInterface
    private interface Wait {
        Object end() throws Exception;
    }

    private static void await(Wait wait) {
        try {
            wait.end();
        } catch (Exception e) {
            throw new IllegalStateException("the others did not come", e);
        }
    }

    private String state(String id) {
        return UploadRows.state(users, sub, id);
    }
}
