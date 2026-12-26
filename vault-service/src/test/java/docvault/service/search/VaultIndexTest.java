package docvault.service.search;

import static docvault.service.search.TestIndexes.count;
import static docvault.service.search.TestIndexes.document;
import static docvault.service.search.TestIndexes.page;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.document.DocumentId;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.apache.lucene.document.Document;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.MatchAllDocsQuery;
import org.apache.lucene.search.ScoreDoc;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Entries in the list and in the search (docs/spec/05, sections 13 and 14). */
@Covers("FR-35")
class VaultIndexTest {

    private final VaultIndex index = VaultIndex.open();

    @AfterEach
    void drop() {
        index.drop();
    }

    @Test
    void anUpdateIsInListAndSearchAtOnce() {
        CatalogueEntry document =
                document(
                        new DocumentId(UUID.randomUUID()),
                        1,
                        "TEST-Ausweis",
                        Optional.of("TEST-Kasse"));

        index.update(
                List.of(document),
                List.of(page(document, 1, "TEST Kinderbetreuungskosten CHF 0.01")));

        assertEquals(List.of(document), index.documents());
        assertEquals(Optional.of(document), index.document(document.documentId()));
        assertEquals(1, count(index, "Ausweis"));
        assertEquals(1, count(index, "Kasse"));
        assertEquals(1, count(index, "Betreuung"));
        assertEquals(1, count(index, "0.01"));
        assertEquals(2, count(index, "TEST"));
        assertEquals(0, count(index, "fehlt"));
    }

    @Test
    void anUpdateReplacesTheEntryWithTheSameKey() {
        CatalogueEntry old = document("TEST-alt");
        index.update(List.of(old), List.of(page(old, 1, "vorher"), page(old, 2, "zweite")));
        CatalogueEntry current = document(old.documentId(), 2, "TEST-neu", Optional.empty());

        for (int time = 0; time < 2; time++) {
            index.update(List.of(current), List.of(page(old, 1, "nachher")));
        }

        assertEquals(List.of(current), index.documents());
        assertEquals(0, count(index, "alt"));
        assertEquals(1, count(index, "neu"));
        assertEquals(0, count(index, "vorher"));
        assertEquals(1, count(index, "nachher"));
        assertEquals(1, count(index, "zweite"));
    }

    @Test
    void aDeletedDocumentTakesOnlyItsOwnPagesAlong() {
        CatalogueEntry first = document("TEST-eins");
        CatalogueEntry second = document("TEST-zwei");
        index.update(
                List.of(first, second),
                List.of(
                        page(first, 1, "Seite"),
                        page(first, 2, "Seite"),
                        page(second, 1, "Seite")));

        index.delete(first.documentId());

        assertEquals(List.of(second), index.documents());
        assertEquals(Optional.empty(), index.document(first.documentId()));
        assertEquals(0, count(index, "eins"));
        assertEquals(1, count(index, "zwei"));
        assertEquals(1, count(index, "Seite"));
    }

    /** A page of a split upload gets another document. Its text stays when the old one goes. */
    @Test
    void aPageCanMoveToAnotherDocument() {
        CatalogueEntry old = document("TEST-alles");
        CatalogueEntry part = document("TEST-Teil");
        index.update(List.of(old), List.of(page(old, 1, "Seite")));

        PageEntry moved = new PageEntry(old.uploadId(), 1, part.documentId(), 1, "Seite");
        index.update(List.of(part), List.of(moved));
        index.delete(old.documentId());

        assertEquals(1, count(index, "Seite"));
        assertEquals(List.of(part), index.documents());
    }

    @Test
    void theKeysAndThePageTextAreStored() {
        CatalogueEntry document = document("TEST");
        PageEntry page = new PageEntry(document.uploadId(), 7, document.documentId(), 3, "Ä\nb");

        index.update(List.of(document), List.of(page));

        String documentId = document.documentId().value().toString();
        assertEquals(
                Set.of(
                        "d:" + documentId + " " + documentId + " null null",
                        "p:" + document.uploadId().value() + ":7 " + documentId + " 3 Ä\nb"),
                index.search((searcher, analyzer) -> stored(searcher)));
    }

    private static Set<String> stored(IndexSearcher searcher) throws IOException {
        Set<String> entries = new TreeSet<>();
        for (ScoreDoc hit : searcher.search(MatchAllDocsQuery.INSTANCE, 10).scoreDocs) {
            Document entry = searcher.storedFields().document(hit.doc);
            entries.add(
                    String.join(
                            " ",
                            entry.get(LuceneIndex.KEY),
                            entry.get(LuceneIndex.DOCUMENT),
                            entry.get(LuceneIndex.PAGE_SET_VERSION),
                            entry.get(LuceneIndex.PAGE_TEXT)));
        }
        return entries;
    }

    /** Else the last one in the list could be another one than the last one in the index. */
    @Test
    void changesAtTheSameTimeLeaveOneVersionInListAndIndex() {
        DocumentId id = new DocumentId(UUID.randomUUID());
        List<CompletableFuture<Void>> writers = new ArrayList<>();
        for (int writer = 0; writer < 4; writer++) {
            int first = writer * 50;
            writers.add(
                    CompletableFuture.runAsync(() -> {
                        for (int version = first; version < first + 50; version++) {
                            String name = "TEST-" + version;
                            index.update(
                                    List.of(document(id, version, name, Optional.empty())),
                                    List.of());
                        }
                    }));
        }
        writers.forEach(CompletableFuture::join);

        CatalogueEntry last = index.document(id).orElseThrow();
        assertEquals(1, index.documents().size());
        String stored =
                index.search((searcher, analyzer) -> {
                    ScoreDoc[] all = searcher.search(MatchAllDocsQuery.INSTANCE, 10).scoreDocs;
                    assertEquals(1, all.length);
                    return searcher.storedFields()
                            .document(all[0].doc)
                            .get(LuceneIndex.CATALOGUE_ENTRY);
                });
        assertEquals(CatalogueJson.write(last), stored);
    }

    @Test
    void aFaultOfASearchReachesTheCallerAndStopsNoOther() {
        index.update(List.of(document("TEST")), List.of());

        assertThrows(
                ArithmeticException.class,
                () ->
                        index.search((searcher, analyzer) -> {
                            throw new ArithmeticException("TEST");
                        }));

        assertEquals(1, count(index, "TEST"));
    }

    /** The cache of Lucene is one for all vaults and holds the words of a search. */
    @Test
    void noSearcherUsesTheSharedCache() {
        IndexSearcher before = index.search((searcher, analyzer) -> searcher);
        index.update(List.of(document("TEST")), List.of());
        IndexSearcher after = index.search((searcher, analyzer) -> searcher);

        assertNotSame(before, after);
        assertNull(before.getQueryCache());
        assertNull(after.getQueryCache());
        assertNotNull(IndexSearcher.getDefaultQueryCache(), "proves nothing");
    }

    @Test
    void twoIndexesShareNothing() {
        VaultIndex other = VaultIndex.open();
        try {
            index.update(List.of(document("TEST")), List.of());

            assertEquals(List.of(), other.documents());
            assertEquals(0, count(other, "TEST"));
        } finally {
            other.drop();
        }
    }
}
