package docvault.service.content;

import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.ValueState;
import docvault.service.document.DocumentContentV1;
import docvault.service.document.DocumentContentV1.Attribute;
import docvault.service.document.DocumentContentV1.Difference;
import docvault.service.document.DocumentContentV1.Duplicate;
import docvault.service.document.DocumentFormat;
import docvault.service.document.Place;
import docvault.service.document.UploadContentV1;
import docvault.service.document.UploadContentV1.MediaType;
import docvault.service.document.UploadContentV1.Page;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.UploadContentV1.Statement;
import docvault.service.document.UploadFormat;
import docvault.service.document.ValueSetFormat;
import docvault.service.period.FilingContentV1;
import docvault.service.period.FilingFormat;
import docvault.service.period.FrozenFilingFormat;
import docvault.service.period.PeriodContentV1;
import docvault.service.period.PeriodContentV1.NotNeeded;
import docvault.service.period.PeriodFormat;
import docvault.service.search.IndexSnapshotContentV1;
import docvault.service.search.IndexSnapshotContentV1.IndexFile;
import docvault.service.search.IndexSnapshotFormat;
import docvault.service.vault.UnlockMethodContentV1;
import docvault.service.vault.UnlockMethodFormat;
import docvault.service.vault.VaultContentV1;
import docvault.service.vault.VaultContentV1.Person;
import docvault.service.vault.VaultContentV1.Role;
import docvault.service.vault.VaultFormat;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * One content per record type with a value in each field. The samples in testdata/formats hold the
 * same values, so a new record type or a new version needs a line here.
 */
final class TestContents {

    /** A format with the content of its newest sample. */
    record Case<T>(RecordFormat<T> format, T content) {

        T read(int formatVersion, byte[] openedContent) {
            return format.read(formatVersion, openedContent);
        }

        byte[] write() {
            return format.write(content);
        }

        @Override
        public String toString() {
            return format.recordType();
        }
    }

    static final UploadContentV1 UPLOAD =
            new UploadContentV1(
                    "TEST-letter.pdf",
                    MediaType.PDF,
                    1970,
                    Optional.of("00".repeat(32)),
                    Optional.of(id(6)),
                    ReadingState.FAILED,
                    Optional.of(2),
                    Optional.of(
                            List.of(
                                    new Page(
                                            1,
                                            true,
                                            new BigDecimal("595.28"),
                                            new BigDecimal("841.89")),
                                    new Page(2, false, new BigDecimal(595), new BigDecimal(842)))),
                    Optional.of("file_damaged"),
                    Optional.of(List.of(2)),
                    Optional.of(Statement.INVALID),
                    List.of(id(4)));

    static final VaultContentV1 VAULT =
            new VaultContentV1(
                    Optional.of("TEST-household"),
                    Optional.of("CH-ZH"),
                    List.of(
                            new Person(id(7), "TEST-Ä", Role.PRIMARY, Optional.of(1970)),
                            new Person(id(8), "TEST-B", Role.CHILD, Optional.empty())));

    static final UnlockMethodContentV1 UNLOCK_METHOD =
            new UnlockMethodContentV1(Optional.of("TEST-label"), Optional.of(1));

    static final PeriodContentV1 PERIOD =
            new PeriodContentV1(
                    1970,
                    "TEST-pack",
                    List.of(
                            new NotNeeded("TEST-pack.check.a", Instant.EPOCH),
                            new NotNeeded("TEST-pack.check.b", Instant.ofEpochMilli(1))));

    static final FilingContentV1 FILING =
            new FilingContentV1(
                    id(12),
                    "TEST-version",
                    List.of(
                            new OwnEntry(
                                    "TEST-pack.own.a",
                                    Optional.of(new Money(new BigDecimal("0.01"), "CHF")),
                                    Optional.empty(),
                                    Optional.of("TEST-note")),
                            new OwnEntry(
                                    "TEST-pack.own.b",
                                    Optional.empty(),
                                    Optional.of("TEST-text"),
                                    Optional.empty())),
                    Optional.of("00".repeat(32)));

    private static final Optional<Place> PLACE = Optional.of(place(1, "0.1", "0.2", "0.3", "0.25"));

    static final DocumentContentV1 DOCUMENT =
            new DocumentContentV1(
                    id(12),
                    Optional.of(1),
                    Optional.of(2),
                    "TEST-letter 1-2",
                    true,
                    Optional.of(found("TEST-pack.type.a")),
                    Optional.of(
                            new Attribute<>(
                                    Optional.of(1970),
                                    ValueState.UNCLEAR,
                                    PLACE,
                                    Optional.of(
                                            new Difference<>(
                                                    1971,
                                                    Optional.of(place(2, "0", "0", "1", "1")))))),
                    Optional.of(
                            new Attribute<>(
                                    Optional.of(id(7)),
                                    ValueState.CHECKED,
                                    Optional.empty(),
                                    Optional.empty())),
                    Optional.of(
                            new Attribute<>(
                                    Optional.empty(),
                                    ValueState.CHECKED,
                                    Optional.empty(),
                                    Optional.of(
                                            new Difference<>("TEST-issuer", Optional.empty())))),
                    Optional.of("TEST-Ä"),
                    Optional.of(found(LocalDate.EPOCH)),
                    Optional.of(
                            new Duplicate(
                                    Duplicate.Kind.SAME_PAPER,
                                    id(5),
                                    Optional.of(Duplicate.Decision.DIFFERENT),
                                    Optional.of(Instant.EPOCH))),
                    Optional.of("TEST-pack"),
                    Optional.of("TEST-version"));

    static final IndexSnapshotContentV1 INDEX_SNAPSHOT =
            new IndexSnapshotContentV1(
                    "2",
                    List.of(
                            new IndexFile("TEST-_0.cfs", id(6), 1970, "00".repeat(32)),
                            new IndexFile("TEST-segments_1", id(4), 0, "11".repeat(32))),
                    "22".repeat(32));

    private TestContents() {}

    static List<Case<?>> all() {
        return List.of(
                new Case<>(new UploadFormat(), UPLOAD),
                new Case<>(new VaultFormat(), VAULT),
                new Case<>(new UnlockMethodFormat(), UNLOCK_METHOD),
                new Case<>(new PeriodFormat(), PERIOD),
                new Case<>(new FilingFormat(), FILING),
                new Case<>(new FrozenFilingFormat(), TestFrozenFiling.CONTENT),
                new Case<>(new DocumentFormat(), DOCUMENT),
                new Case<>(new ValueSetFormat(), TestValueSet.CONTENT),
                new Case<>(new IndexSnapshotFormat(), INDEX_SNAPSHOT));
    }

    private static <T> Attribute<T> found(T value) {
        return new Attribute<>(Optional.of(value), ValueState.MACHINE, PLACE, Optional.empty());
    }

    private static Place place(int page, String... box) {
        return new Place(page, Stream.of(box).map(BigDecimal::new).toList());
    }

    static UUID id(int number) {
        return UUID.fromString("00000000-0000-4000-8000-%012d".formatted(number));
    }
}
