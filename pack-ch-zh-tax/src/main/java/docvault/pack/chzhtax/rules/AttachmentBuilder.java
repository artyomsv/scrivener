package docvault.pack.chzhtax.rules;

import docvault.pack.api.Attachment;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.GuideSection;
import docvault.pack.api.ListRow;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Makes the list of papers for the canton. ZHprivateTax decides in the end what it needs. */
final class AttachmentBuilder {

    /** A row without a date stands at the end. */
    private static final Comparator<ListRow> BY_DATE =
            Comparator.comparing(row -> row.date().orElse(LocalDate.MAX));

    private final RuleSet rules;
    private final YearFacts facts;
    private final UsedLines guide;

    AttachmentBuilder(RuleSet rules, YearFacts unsorted, List<GuideSection> sections) {
        this.rules = rules;
        this.facts = SortedFacts.of(unsorted);
        this.guide = new UsedLines(rules, sections);
    }

    List<Attachment> attachments() {
        return rules.attachments().stream().flatMap(rule -> attachment(rule).stream()).toList();
    }

    private Optional<Attachment> attachment(AttachmentRule rule) {
        List<DocumentFact> documents = facts.documents().stream().filter(rule::takes).toList();
        Set<UUID> values =
                documents.stream()
                        .flatMap(document -> document.values().stream())
                        .map(ValueFact::valueId)
                        .collect(Collectors.toSet());
        boolean used = rule.lines().stream().anyMatch(line -> guide.isUsed(line, values));
        if (!used && documents.isEmpty()) {
            return Optional.empty();
        }
        boolean required =
                switch (rule.need()) {
                    case IF_USED -> used;
                    case WITH_PAPER -> !documents.isEmpty();
                    case NEVER -> false;
                };
        return Optional.of(
                new Attachment(
                        rule.id(),
                        rule.id(),
                        documents.stream().map(DocumentFact::documentId).toList(),
                        required,
                        rows(rule)));
    }

    private List<ListRow> rows(AttachmentRule rule) {
        return rule.rows().stream()
                .flatMap(source -> source.rows(facts, guide).stream())
                .sorted(BY_DATE)
                .toList();
    }
}
