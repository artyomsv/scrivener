package docvault.service.document;

import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.search.CatalogueEntry;
import docvault.service.search.CatalogueEntry.Duplicate;
import docvault.service.search.CatalogueEntry.Duplicate.Decision;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BinaryOperator;

/**
 * Which of several copies of one paper counts (docs/spec/05, section 11.3). Exactly one of them
 * counts, also when the first one is gone. Else an amount would count twice.
 */
final class PaperCopies {

    /** What a paper is in the facts of its year. */
    enum Part {
        COUNTS,
        /** The user must decide first. */
        OPEN,
        /** The user said that it is the same paper as another one. */
        SAME
    }

    /** A paper that nobody read has no values yet. The ID is compared as PostgreSQL does it. */
    private static final Comparator<CatalogueEntry> BEST_FIRST =
            Comparator.comparing((CatalogueEntry paper) -> !isRead(paper))
                    .thenComparing(CatalogueEntry::uploadedAt)
                    .thenComparing(paper -> paper.documentId().value().toString());

    /** All papers, also the blocked ones, because a mark can lead through them. */
    private final Map<DocumentId, CatalogueEntry> papers = new HashMap<>();

    /** By the end of its marks: the one paper of a group that counts. */
    private final Map<DocumentId, CatalogueEntry> counting = new HashMap<>();

    /**
     * @param all all papers of the vault, of each year and in each state
     */
    PaperCopies(Collection<CatalogueEntry> all) {
        all.forEach(paper -> papers.put(paper.documentId(), paper));
        for (CatalogueEntry paper : all) {
            if (canCount(paper)) {
                counting.merge(endOf(paper), paper, BinaryOperator.minBy(BEST_FIRST));
            }
        }
        // The first paper of a group counts as long as it is there. Its copies never do.
        counting.replaceAll((end, best) ->
                isFirst(end) && isRead(best) && isRead(papers.get(end)) ? papers.get(end) : best);
    }

    /**
     * @param paper not a blocked one
     */
    Part of(CatalogueEntry paper) {
        if (paper.equals(counting.get(endOf(paper)))) {
            return Part.COUNTS;
        }
        // An answer about a paper that cannot count is no answer about the one that does.
        boolean isDecided =
                firstOf(paper).map(papers::get).isPresent()
                        && paper.duplicate().flatMap(Duplicate::decision).isPresent();
        return isDecided ? Part.SAME : Part.OPEN;
    }

    /**
     * Goes from mark to mark. The end is a paper that is no copy, one that is gone, or for a circle
     * the smallest ID in it.
     */
    private DocumentId endOf(CatalogueEntry paper) {
        List<DocumentId> way = new ArrayList<>();
        DocumentId here = paper.documentId();
        while (!way.contains(here)) {
            way.add(here);
            Optional<DocumentId> next =
                    Optional.ofNullable(papers.get(here)).flatMap(PaperCopies::firstOf);
            if (next.isEmpty()) {
                return here;
            }
            here = next.get();
        }
        return way.subList(way.indexOf(here), way.size()).stream()
                .min(Comparator.comparing(id -> id.value().toString()))
                .orElseThrow();
    }

    private boolean isFirst(DocumentId id) {
        CatalogueEntry paper = papers.get(id);
        return paper != null && canCount(paper) && firstOf(paper).isEmpty();
    }

    private static boolean canCount(CatalogueEntry paper) {
        return paper.readingState() != ReadingState.BLOCKED;
    }

    private static boolean isRead(CatalogueEntry paper) {
        return paper.readingState() == ReadingState.READ;
    }

    /** Empty when the paper is no copy, or when the user said that it is another one. */
    private static Optional<DocumentId> firstOf(CatalogueEntry paper) {
        return paper.duplicate()
                .filter(mark -> !mark.decision().equals(Optional.of(Decision.DIFFERENT)))
                .map(Duplicate::otherDocumentId);
    }
}
