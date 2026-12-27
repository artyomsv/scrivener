package docvault.service.document;

import docvault.service.search.CatalogueEntry;
import docvault.service.search.CatalogueEntry.Duplicate;
import docvault.service.search.CatalogueEntry.Duplicate.Decision;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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

    private static final Comparator<CatalogueEntry> OLDEST_FIRST =
            Comparator.comparing(CatalogueEntry::uploadedAt)
                    .thenComparing(paper -> paper.documentId().value());

    private final Set<DocumentId> present = new HashSet<>();

    /** By the first paper that is gone: the copy that takes its place. */
    private final Map<DocumentId, CatalogueEntry> next = new HashMap<>();

    /**
     * @param papers all papers of the vault that can count, of each year
     */
    PaperCopies(Collection<CatalogueEntry> papers) {
        papers.forEach(paper -> present.add(paper.documentId()));
        for (CatalogueEntry paper : papers) {
            firstOf(paper)
                    .filter(first -> !present.contains(first))
                    .ifPresent(
                            first -> next.merge(first, paper, BinaryOperator.minBy(OLDEST_FIRST)));
        }
    }

    Part of(CatalogueEntry paper) {
        Optional<DocumentId> first = firstOf(paper);
        if (first.isEmpty()
                || !present.contains(first.get())
                || paper.equals(next.get(first.get()))) {
            return Part.COUNTS;
        }
        // The answer of the user was about the paper that is gone.
        boolean isDecided =
                present.contains(first.get())
                        && paper.duplicate().flatMap(Duplicate::decision).isPresent();
        return isDecided ? Part.SAME : Part.OPEN;
    }

    /** Empty when the paper is no copy, or when the user said that it is another one. */
    private static Optional<DocumentId> firstOf(CatalogueEntry paper) {
        return paper.duplicate()
                .filter(mark -> !mark.decision().equals(Optional.of(Decision.DIFFERENT)))
                .map(Duplicate::otherDocumentId);
    }
}
