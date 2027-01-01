package docvault.service.document;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.PersonFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.YearFacts;
import docvault.service.document.PaperCopies.Part;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.search.CatalogueEntry;
import docvault.service.search.CatalogueEntry.Attribute;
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
import java.util.UUID;
import java.util.function.Predicate;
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
        List<CatalogueEntry> usable =
                all.stream().filter(paper -> paper.readingState() != ReadingState.BLOCKED).toList();
        PaperCopies copies = new PaperCopies(all);
        List<CatalogueEntry> ofYear =
                usable.stream()
                        .filter(paper -> valueOf(paper.year()).equals(Optional.of(year)))
                        .toList();
        List<CatalogueEntry> single =
                ofYear.stream().filter(paper -> copies.of(paper) == Part.COUNTS).toList();
        Set<UUID> known = persons.stream().map(Person::personId).collect(Collectors.toSet());
        List<DocumentFact> facts =
                single.stream()
                        .filter(paper -> valueOf(paper.type()).isPresent())
                        .sorted(Comparator.comparing(paper -> paper.documentId().value()))
                        .map(paper -> fact(paper, known))
                        .toList();
        return new YearPapers(
                new YearFacts(year, persons.stream().map(YearFactsBuilder::person).toList(), facts),
                count(ofYear, paper -> copies.of(paper) == Part.OPEN),
                single.size() - facts.size(),
                count(usable, paper -> hasNoYear(paper) && copies.of(paper) != Part.SAME));
    }

    private static int count(List<CatalogueEntry> papers, Predicate<CatalogueEntry> kind) {
        return Math.toIntExact(papers.stream().filter(kind).count());
    }

    /** False when a person said that the paper has no year. */
    private static boolean hasNoYear(CatalogueEntry paper) {
        return valueOf(paper.year()).isEmpty() && !isChecked(paper.year());
    }

    /** A checked amount in a guessed year, or of a guessed person, is not checked. */
    private static boolean isSure(CatalogueEntry paper, Set<UUID> persons) {
        return isChecked(paper.type())
                && isChecked(paper.year())
                && (persons.size() <= 1 || isChecked(paper.person()))
                && valueOf(paper.person()).stream().allMatch(persons::contains);
    }

    /** An open question about a newer reading is not checked too. */
    private static boolean isChecked(Optional<? extends Attribute<?>> attribute) {
        return attribute
                .filter(found -> found.state() == ValueState.CHECKED && !found.differs())
                .isPresent();
    }

    private static <T> Optional<T> valueOf(Optional<Attribute<T>> attribute) {
        return attribute.flatMap(Attribute::value);
    }

    private static PersonFact person(Person person) {
        return new PersonFact(person.personId(), person.role().name(), person.birthYear());
    }

    private static DocumentFact fact(CatalogueEntry paper, Set<UUID> persons) {
        boolean isSure = isSure(paper, persons);
        return new DocumentFact(
                paper.documentId().value(),
                valueOf(paper.type()).orElseThrow(),
                valueOf(paper.person()),
                valueOf(paper.issuer()),
                paper.values().stream()
                        .filter(value -> !value.dismissed())
                        .sorted(Comparator.comparing(Value::valueId))
                        .map(value ->
                                fact(
                                        value,
                                        isSure && isSure(value, persons),
                                        valueOf(paper.person())))
                        .toList());
    }

    private static boolean isSure(Value value, Set<UUID> persons) {
        return !value.differs() && value.personId().stream().allMatch(persons::contains);
    }

    /** Only CHECKED goes down. UNCLEAR stays, because MACHINE would look better than it is. */
    private static ValueFact fact(Value value, boolean isSure, Optional<UUID> holder) {
        boolean isTooGood = value.state() == ValueState.CHECKED && !isSure;
        return new ValueFact(
                value.valueId(),
                value.fieldId(),
                value.type(),
                value.text(),
                value.money(),
                isTooGood ? ValueState.MACHINE : value.state(),
                value.personId().isEmpty()
                        ? holder
                        : value.personId().filter(name -> !holder.equals(Optional.of(name))),
                value.row());
    }
}
