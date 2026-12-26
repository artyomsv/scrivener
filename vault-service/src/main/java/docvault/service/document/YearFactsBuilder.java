package docvault.service.document;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.PersonFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.YearFacts;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.search.CatalogueEntry;
import docvault.service.search.CatalogueEntry.Attribute;
import docvault.service.search.CatalogueEntry.Duplicate;
import docvault.service.search.CatalogueEntry.Duplicate.Decision;
import docvault.service.search.CatalogueEntry.Value;
import docvault.service.search.VaultIndexes;
import docvault.service.session.OpenVault;
import docvault.service.vault.VaultContentV1.Person;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Makes the facts of a year from the catalogue of the open vault (docs/spec/05, section 12.1). No
 * other code gives data to a pack.
 */
@Singleton
public class YearFactsBuilder {

    private final VaultIndexes indexes;

    @Inject
    public YearFactsBuilder(VaultIndexes indexes) {
        this.indexes = indexes;
    }

    /**
     * The same content of the vault always gives the same facts.
     *
     * @param persons all persons of this vault
     */
    public YearPapers of(OpenVault vault, List<Person> persons, int year) {
        return build(indexes.of(vault).documents(), persons, year);
    }

    static YearPapers build(List<CatalogueEntry> all, List<Person> persons, int year) {
        Set<DocumentId> known =
                all.stream().map(CatalogueEntry::documentId).collect(Collectors.toSet());
        List<CatalogueEntry> ofYear =
                all.stream()
                        .filter(paper -> paper.readingState() != ReadingState.BLOCKED)
                        .filter(paper -> valueOf(paper.year()).equals(Optional.of(year)))
                        .toList();
        List<CatalogueEntry> single =
                ofYear.stream().filter(paper -> mark(paper, known).isEmpty()).toList();
        List<DocumentFact> facts =
                single.stream()
                        .filter(paper -> valueOf(paper.type()).isPresent())
                        .sorted(Comparator.comparing(paper -> paper.documentId().value()))
                        .map(paper -> fact(paper, isSure(paper, persons)))
                        .toList();
        long open =
                ofYear.stream()
                        .flatMap(paper -> mark(paper, known).stream())
                        .filter(mark -> mark.decision().isEmpty())
                        .count();
        return new YearPapers(
                new YearFacts(year, persons.stream().map(YearFactsBuilder::person).toList(), facts),
                Math.toIntExact(open),
                single.size() - facts.size());
    }

    /**
     * The mark that keeps a paper out of the facts. When the first paper is deleted, the later one
     * counts again.
     */
    private static Optional<Duplicate> mark(CatalogueEntry paper, Set<DocumentId> known) {
        return paper.duplicate()
                .filter(mark -> known.contains(mark.otherDocumentId()))
                .filter(mark -> !mark.decision().equals(Optional.of(Decision.DIFFERENT)));
    }

    /** A checked amount in a guessed year, or of a guessed person, is not checked. */
    private static boolean isSure(CatalogueEntry paper, List<Person> persons) {
        return isChecked(paper.type())
                && isChecked(paper.year())
                && (persons.size() <= 1 || isChecked(paper.person()));
    }

    private static boolean isChecked(Optional<? extends Attribute<?>> attribute) {
        return attribute.filter(found -> found.state() == ValueState.CHECKED).isPresent();
    }

    private static <T> Optional<T> valueOf(Optional<Attribute<T>> attribute) {
        return attribute.flatMap(Attribute::value);
    }

    private static PersonFact person(Person person) {
        return new PersonFact(person.personId(), person.role().name(), person.birthYear());
    }

    private static DocumentFact fact(CatalogueEntry paper, boolean isSure) {
        return new DocumentFact(
                paper.documentId().value(),
                valueOf(paper.type()).orElseThrow(),
                valueOf(paper.person()),
                valueOf(paper.issuer()),
                paper.values().stream()
                        .filter(value -> !value.dismissed())
                        .sorted(Comparator.comparing(Value::valueId))
                        .map(value -> fact(value, isSure))
                        .toList());
    }

    /** Only CHECKED goes down. UNCLEAR stays, because MACHINE would look better than it is. */
    private static ValueFact fact(Value value, boolean isSure) {
        boolean isTooGood = value.state() == ValueState.CHECKED && !isSure;
        return new ValueFact(
                value.valueId(),
                value.fieldId(),
                value.type(),
                value.text(),
                value.money(),
                isTooGood ? ValueState.MACHINE : value.state(),
                value.personId(),
                value.row());
    }
}
