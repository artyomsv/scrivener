package docvault.service.search;

import docvault.service.document.DocumentId;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * The search index and the document catalogue of one open vault (docs/spec/05, sections 13 and 14).
 * {@link VaultIndexes} gives it for an open vault. Work that goes on after the end of its use, as
 * the update after a commit, may keep it: after the lock it holds nothing and refuses each call.
 */
public final class VaultIndex {

    /** All that holds content. */
    private record Inside(LuceneIndex lucene, Map<DocumentId, CatalogueEntry> catalogue) {}

    @FunctionalInterface
    private interface Work<T> {
        T with(Inside inside) throws IOException;
    }

    @FunctionalInterface
    private interface Change {
        void on(Inside inside) throws IOException;
    }

    /** Each call holds the read side. The drop takes the write side. */
    private final ReentrantReadWriteLock uses = new ReentrantReadWriteLock();

    /** One change after the other, so index and catalogue keep the same one of two. */
    private final ReentrantLock changes = new ReentrantLock();

    /** Null after the drop. The lock {@link #uses} guards it. */
    private Inside inside;

    private VaultIndex(LuceneIndex lucene) {
        this.inside = new Inside(lucene, new ConcurrentHashMap<>());
    }

    /** An empty index. */
    static VaultIndex open() {
        try {
            return new VaultIndex(new LuceneIndex());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Adds entries, or replaces those with the same key. The caller has written the records before.
     * After this call, each list and search sees the change. After a fault, the index can hold a
     * part of it; the same call can be repeated.
     */
    public void update(List<CatalogueEntry> documents, List<PageEntry> pages) {
        change(open -> {
            for (CatalogueEntry document : documents) {
                open.lucene().put(document);
            }
            for (PageEntry page : pages) {
                open.lucene().put(page);
            }
            open.lucene().refresh();
            for (CatalogueEntry document : documents) {
                open.catalogue().put(document.documentId(), document);
            }
        });
    }

    /** Takes a document and its pages out of the list and the search. */
    public void delete(DocumentId document) {
        change(open -> {
            open.lucene().delete(document);
            open.lucene().refresh();
            open.catalogue().remove(document);
        });
    }

    /** All documents, in no order. */
    public List<CatalogueEntry> documents() {
        return use(open -> List.copyOf(open.catalogue().values()));
    }

    public Optional<CatalogueEntry> document(DocumentId id) {
        return use(open -> Optional.ofNullable(open.catalogue().get(id)));
    }

    public <T> T search(IndexSearch<T> search) {
        return use(open -> open.lucene().search(search));
    }

    /**
     * Waits for the calls that run, then forgets everything. Java uses the memory again later; it
     * is not overwritten. A second call does nothing.
     */
    void drop() {
        uses.writeLock().lock();
        try {
            Inside last = inside;
            inside = null;
            if (last != null) {
                last.lucene().close();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            uses.writeLock().unlock();
        }
    }

    private void change(Change change) {
        use(open -> {
            changes.lock();
            try {
                change.on(open);
                return null;
            } finally {
                changes.unlock();
            }
        });
    }

    private <T> T use(Work<T> work) {
        uses.readLock().lock();
        try {
            if (inside == null) {
                throw new Refusal(ErrorCode.VAULT_LOCKED);
            }
            return work.with(inside);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            uses.readLock().unlock();
        }
    }
}
