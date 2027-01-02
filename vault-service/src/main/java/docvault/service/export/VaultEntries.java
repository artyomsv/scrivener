package docvault.service.export;

import docvault.service.document.AttributeView;
import docvault.service.document.DocumentContentV1.Duplicate;
import docvault.service.document.DocumentView;
import docvault.service.document.KeptOriginal.Reason;
import docvault.service.document.ListedPapers.ListedMark;
import docvault.service.document.ListedPapers.Papers;
import docvault.service.export.VaultFile.Copy;
import docvault.service.export.VaultFile.KeyEntry;
import docvault.service.export.VaultFile.NewerValue;
import docvault.service.export.VaultFile.NotNeeded;
import docvault.service.export.VaultFile.PersonEntry;
import docvault.service.export.VaultFile.SamePaper;
import docvault.service.export.VaultFile.VaultEntry;
import docvault.service.export.VaultFile.YearEntry;
import docvault.service.period.ListedYears.ListedYear;
import docvault.service.vault.ListedVault.Household;
import docvault.service.vault.ListedVault.ListedKey;
import docvault.service.vault.OpenedRecord;
import docvault.service.vault.UnlockMethodContentV1;
import docvault.service.vault.VaultContentV1;
import docvault.service.vault.VaultContentV1.Person;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Makes the entries of data/vault.json from the opened records. It opens and reads nothing. */
final class VaultEntries {

    private final Household vault;
    private final Papers papers;
    private final Map<UUID, String> persons;
    private final UnaryOperator<String> typeNames;

    /**
     * @param typeNames gives the name of a type for its ID, or the ID when nobody knows it
     */
    VaultEntries(Household vault, Papers papers, UnaryOperator<String> typeNames) {
        this.vault = vault;
        this.papers = papers;
        this.persons =
                vault.content().map(VaultContentV1::persons).orElse(List.of()).stream()
                        .collect(Collectors.toMap(Person::personId, Person::name));
        this.typeNames = typeNames;
    }

    /** By the ID. Empty when the vault does not open. */
    Map<UUID, String> personNames() {
        return persons;
    }

    VaultFile of(Instant at, List<ListedYear> years) {
        return new VaultFile(
                VaultFile.FORMAT_VERSION,
                at,
                vaultEntry(),
                personEntries(),
                years.stream().map(VaultEntries::year).toList(),
                vault.keys().stream().map(VaultEntries::key).toList(),
                papers.documents().stream().flatMap(this::newerValues).toList(),
                samePapers());
    }

    private VaultEntry vaultEntry() {
        return vault.content()
                .map(content ->
                        new VaultEntry(
                                vault.id(),
                                content.name().orElse(null),
                                content.jurisdiction().orElse(null),
                                null))
                .orElseGet(() ->
                        new VaultEntry(
                                vault.id(), null, null, Reason.RECORD_CONTENT_DAMAGED.toString()));
    }

    /**
     * The persons are a part of the vault. When it does not open, only the documents still know the
     * IDs of some of them.
     */
    private List<PersonEntry> personEntries() {
        List<PersonEntry> before = PERSONS.getAndSet(ownPersons());
        return Stream.concat(before.stream(), ownPersons().stream()).distinct().toList();
    }

    private static final AtomicReference<List<PersonEntry>> PERSONS =
            new AtomicReference<>(List.of());

    private List<PersonEntry> ownPersons() {
        return vault.content()
                .map(content -> content.persons().stream().map(VaultEntries::person).toList())
                .orElseGet(() ->
                        papers.documents().stream()
                                .flatMap(VaultEntries::personsOf)
                                .distinct()
                                .map(VaultEntries::lostPerson)
                                .toList());
    }

    private static PersonEntry person(Person person) {
        return new PersonEntry(
                person.personId(),
                person.name(),
                person.role(),
                person.birthYear().orElse(null),
                null);
    }

    private static PersonEntry lostPerson(UUID id) {
        return new PersonEntry(id, null, null, null, Reason.RECORD_CONTENT_DAMAGED.toString());
    }

    private static Stream<UUID> personsOf(DocumentView document) {
        AttributeView<UUID> person = document.person();
        if (person == null) {
            return Stream.empty();
        }
        UUID newer = person.differs() == null ? null : person.differs().value();
        return Stream.of(person.value(), newer).filter(Objects::nonNull);
    }

    private static YearEntry year(ListedYear year) {
        return year.content()
                .content()
                .map(content ->
                        new YearEntry(
                                year.id(),
                                content.year(),
                                content.packId(),
                                content.notNeeded().stream()
                                        .map(mark -> new NotNeeded(mark.itemId(), mark.at()))
                                        .toList(),
                                null))
                .orElseGet(() ->
                        new YearEntry(year.id(), null, null, null, problemOf(year.content())));
    }

    private static KeyEntry key(ListedKey key) {
        return new KeyEntry(
                key.id(),
                key.kind(),
                key.state(),
                key.content().content().flatMap(UnlockMethodContentV1::label).orElse(null),
                key.content().content().flatMap(UnlockMethodContentV1::keyNumber).orElse(null),
                key.createdAt(),
                problemOf(key.content()));
    }

    /** Null for a record that opens. */
    private static String problemOf(OpenedRecord<?> record) {
        if (record.content().isPresent()) {
            return null;
        }
        return (record.isOldKeyMissing() ? Reason.OLD_KEY_MISSING : Reason.RECORD_CONTENT_DAMAGED)
                .toString();
    }

    private Stream<NewerValue> newerValues(DocumentView document) {
        UUID id = document.id();
        return Stream.of(
                        newer(id, "type", document.type(), typeNames, type -> type),
                        newer(id, "year", document.year(), String::valueOf, year -> null),
                        newer(id, "person", document.person(), this::nameOf, UUID::toString),
                        newer(id, "issuer", document.issuer(), issuer -> issuer, issuer -> null),
                        newer(
                                id,
                                "document_date",
                                document.documentDate(),
                                String::valueOf,
                                date -> null))
                .flatMap(one -> one);
    }

    private String nameOf(UUID person) {
        return persons.getOrDefault(person, person.toString());
    }

    private static <T> Stream<NewerValue> newer(
            UUID document,
            String property,
            AttributeView<T> stored,
            Function<T, String> text,
            Function<T, String> id) {
        if (stored == null || stored.differs() == null) {
            return Stream.empty();
        }
        T value = stored.differs().value();
        return Stream.of(
                new NewerValue(
                        document,
                        property,
                        DocumentsTable.wordOf(stored.state()),
                        text.apply(value),
                        id.apply(value)));
    }

    /** In the order of the first copy of each group. */
    private List<SamePaper> samePapers() {
        Map<UUID, List<Copy>> groups = new LinkedHashMap<>();
        for (ListedMark one : papers.marks()) {
            Duplicate mark = one.mark();
            groups.computeIfAbsent(mark.otherDocumentId(), first -> new ArrayList<>())
                    .add(
                            new Copy(
                                    one.document(),
                                    mark.kind(),
                                    mark.decision().orElse(null),
                                    mark.decidedAt().orElse(null)));
        }
        return groups.entrySet().stream()
                .map(group -> new SamePaper(group.getKey(), group.getValue()))
                .toList();
    }
}
