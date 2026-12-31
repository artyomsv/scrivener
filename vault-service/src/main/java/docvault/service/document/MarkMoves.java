package docvault.service.document;

import docvault.service.document.DocumentContentV1.Duplicate;
import docvault.service.document.DocumentContentV1.Duplicate.Decision;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * Where the marks of the copies go when their first paper goes away (docs/spec/05, section 11.3). A
 * mark that moves never names a paper that goes, and never a copy. Else two papers would count
 * after a restore, because a restore deletes without an open vault and moves no mark. Two kinds of
 * marks do not move and go on to name the paper that is gone: those of a group in which no copy can
 * count, and the one of a document that does not open, which is not in the list at all.
 */
final class MarkMoves {

    /**
     * A document with its mark.
     *
     * @param mark empty for a document that is no copy, and for one that does not open
     */
    // holds content
    record Paper(DocumentId id, UploadId upload, Optional<Duplicate> mark) {

        @Override
        public String toString() {
            return "Paper[" + id.value() + "]";
        }

        /** Empty also when the user said that it is another paper. */
        private Optional<DocumentId> first() {
            return mark.filter(found -> !isDifferent(found))
                    .map(found -> new DocumentId(found.otherDocumentId()));
        }
    }

    /** What decides which copy takes the place. An upload that is BLOCKED has no rank. */
    record Rank(boolean isRead, Instant uploadedAt) {}

    /** Compares as PostgreSQL does it. UUID.compareTo has a sign and gives another order. */
    private static final Comparator<DocumentId> BY_ID =
            Comparator.comparing(id -> id.value().toString());

    private static final Comparator<Rank> READ_FIRST =
            Comparator.comparing((Rank rank) -> !rank.isRead()).thenComparing(Rank::uploadedAt);

    private final Map<DocumentId, Paper> papers = new HashMap<>();
    private final Set<DocumentId> gone;

    /** Papers whose answer "another paper" was about one that goes. */
    private final List<Paper> different = new ArrayList<>();

    /** By the paper that they name after the deletion, or by one that goes when there is none. */
    private final Map<DocumentId, List<Paper>> copies = new TreeMap<>(BY_ID);

    /**
     * @param all all documents of the vault, also those that go
     */
    MarkMoves(Collection<Paper> all, Set<DocumentId> gone) {
        this.gone = Set.copyOf(gone);
        all.forEach(paper -> papers.put(paper.id(), paper));
        for (Paper paper : all) {
            // Planted fault J: a paper of the same call can take the place.
            if (paper.mark().isPresent()) {
                sort(paper, paper.mark().get());
            }
        }
    }

    private void sort(Paper paper, Duplicate mark) {
        DocumentId other = new DocumentId(mark.otherDocumentId());
        if (!gone.contains(other)) {
            return;
        }
        if (isDifferent(mark)) {
            different.add(paper);
        } else {
            copies.computeIfAbsent(endOf(other), end -> new ArrayList<>()).add(paper);
        }
    }

    /**
     * Goes from mark to mark through the papers that go. The end is the first one that stays, or
     * the last one that goes. For a circle it is the smallest ID in it.
     */
    private DocumentId endOf(DocumentId start) {
        // Planted fault K: the mark of one deleted paper alone is ignored.
        if (gone.size() == 1) {
            return start;
        }
        List<DocumentId> way = new ArrayList<>();
        DocumentId here = start;
        while (gone.contains(here) && !way.contains(here)) {
            way.add(here);
            Optional<DocumentId> next =
                    Optional.ofNullable(papers.get(here))
                            .flatMap(Paper::first)
                            .filter(papers::containsKey);
            if (next.isEmpty()) {
                return here;
            }
            here = next.get();
        }
        return way.contains(here)
                ? way.subList(way.indexOf(here), way.size()).stream().min(BY_ID).orElseThrow()
                : here;
    }

    /** The uploads that need a rank: those of the copies whose first paper has no other one. */
    Set<UploadId> uploads() {
        Set<UploadId> uploads = new HashSet<>();
        copies.forEach((end, group) -> {
            if (needsAnother(end, group)) {
                group.forEach(paper -> uploads.add(paper.upload()));
            }
        });
        return uploads;
    }

    /** Also when the end is one of the copies: somebody made a circle, and none may name itself. */
    private boolean needsAnother(DocumentId end, List<Paper> group) {
        return gone.contains(end) || group.stream().anyMatch(paper -> paper.id().equals(end));
    }

    /**
     * The new mark of each document that gets another one, in the order of the IDs. Empty: it loses
     * its mark. When no copy can count, their marks stay, and the facts take one as soon as it can.
     *
     * @param ranks by the upload. One without a rank can not count
     */
    Map<DocumentId, Optional<Duplicate>> moves(Map<UploadId, Rank> ranks) {
        Map<DocumentId, Optional<Duplicate>> moves = new TreeMap<>(BY_ID);
        // Planted fault L: the answer "another paper" stays.
        copies.forEach((end, group) -> {
            Optional<DocumentId> first =
                    needsAnother(end, group) ? bestOf(group, ranks) : Optional.of(end);
            first.ifPresent(id -> group.forEach(paper -> moves.put(paper.id(), named(paper, id))));
        });
        return moves;
    }

    private static Optional<DocumentId> bestOf(List<Paper> group, Map<UploadId, Rank> ranks) {
        return group.stream()
                .filter(paper -> ranks.containsKey(paper.upload()))
                .min(
                        Comparator.comparing((Paper paper) -> ranks.get(paper.upload()), READ_FIRST)
                                .thenComparing(Paper::id, BY_ID))
                .map(Paper::id);
    }

    /** Without a decision: the answer of the user was about the paper that is gone. */
    private static Optional<Duplicate> named(Paper paper, DocumentId first) {
        return paper.mark()
                .filter(mark -> !paper.id().equals(first))
                .map(mark ->
                        new Duplicate(
                                mark.kind(), first.value(), Optional.empty(), Optional.empty()));
    }

    private static boolean isDifferent(Duplicate mark) {
        return mark.decision().equals(Optional.of(Decision.DIFFERENT));
    }
}
