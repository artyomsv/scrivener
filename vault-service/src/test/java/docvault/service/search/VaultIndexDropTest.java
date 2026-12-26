package docvault.service.search;

import static docvault.service.search.TestIndexes.count;
import static docvault.service.search.TestIndexes.document;
import static docvault.service.search.TestIndexes.page;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.lang.ref.Reference;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** The end of an index at the lock (docs/spec/05, section 14.7). */
@Covers("NFR-02")
class VaultIndexDropTest {

    /** Somebody can still hold the index. It leads to no entry, no file and no text. */
    @Test
    void afterTheDropNothingInsideCanBeReached() {
        VaultIndex index = VaultIndex.open();
        fill(index);
        List<WeakReference<Object>> inside = TestIndexes.weaklyInside(index);
        System.gc();
        assertEquals(8, inside.size());
        assertFalse(inside.stream().anyMatch(part -> part.get() == null), "proves nothing");

        index.drop();

        try {
            TestIndexes.until(() -> TestIndexes.areGone(inside));
        } finally {
            Reference.reachabilityFence(index);
        }
    }

    /** Two documents, a page and a search. So the buffers of this thread hold a text too. */
    private static void fill(VaultIndex index) {
        CatalogueEntry document = document("TEST-eins");
        index.update(
                List.of(document, document("TEST-zwei")), List.of(page(document, 1, "TEST Seite")));
        assertEquals(1, count(index, "Seite"));
    }

    @Test
    void afterTheDropEachCallIsRefused() {
        VaultIndex index = VaultIndex.open();
        CatalogueEntry document = document("TEST");
        index.update(List.of(document), List.of());

        index.drop();
        index.drop();

        assertLocked(index::documents);
        assertLocked(() -> index.document(document.documentId()));
        assertLocked(() -> index.update(List.of(document), List.of()));
        assertLocked(() -> index.delete(document.documentId()));
        assertLocked(() -> index.search((searcher, analyzer) -> searcher.count(null)));
    }

    @Test
    void theDropWaitsForASearchThatRuns() {
        VaultIndex index = VaultIndex.open();
        index.update(List.of(document("TEST")), List.of());
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch goOn = new CountDownLatch(1);
        CompletableFuture<Integer> search =
                CompletableFuture.supplyAsync(() ->
                        index.search((searcher, analyzer) -> {
                            started.countDown();
                            await(goOn);
                            return searcher.storedFields().document(0).getFields().size();
                        }));
        await(started);

        CompletableFuture<Void> drop = CompletableFuture.runAsync(index::drop);
        // Without the wait it would be ready long before this time ends.
        assertThrows(TimeoutException.class, () -> drop.get(300, TimeUnit.MILLISECONDS));
        goOn.countDown();

        assertEquals(3, search.join());
        drop.join();
        assertLocked(index::documents);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(30, TimeUnit.SECONDS)) {
                throw new IllegalStateException("nothing came");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static void assertLocked(Executable call) {
        assertEquals(ErrorCode.VAULT_LOCKED, assertThrows(Refusal.class, call).code());
    }
}
