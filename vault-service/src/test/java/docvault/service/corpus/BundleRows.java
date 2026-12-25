package docvault.service.corpus;

import docvault.service.corpus.ReleaseBundle.SourceText;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/** Source versions for the tests of the bundle. The first two are those of the shared sample. */
final class BundleRows {

    static final UUID FIRST = UUID.fromString("00000000-0000-4000-8000-000000000001");

    /** As a signed number it comes before {@link #FIRST}. */
    static final UUID LAST = UUID.fromString("f0000000-0000-4000-8000-000000000001");

    private static final SourceId SOURCE =
            new SourceId(UUID.fromString("00000000-0000-4000-8000-000000000002"));

    private static final Validity ALL =
            new Validity(
                    1970,
                    OptionalInt.of(1971),
                    Optional.of(LocalDate.EPOCH),
                    Optional.of(LocalDate.EPOCH.plusDays(1)),
                    LocalDate.EPOCH.plusDays(2),
                    Optional.of("TEST-need"));

    private static final Validity LITTLE =
            new Validity(
                    1972,
                    OptionalInt.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    LocalDate.EPOCH,
                    Optional.empty());

    private BundleRows() {}

    static SourceText full() {
        return text(
                FIRST,
                SourceVersionState.APPROVED,
                "CH-ZH",
                ALL,
                List.of(
                        "TEST-heading\n\nTEST Müller\tCHF 0.01\n\nTEST-heading 2\n\nTEST €",
                        "",
                        "TEST-end"));
    }

    static SourceText small() {
        return text(LAST, SourceVersionState.APPROVED, "CH", LITTLE, List.of(""));
    }

    static SourceText in(SourceVersionState state) {
        return text(LAST, state, "CH", LITTLE, List.of(""));
    }

    /** One page with this text. */
    static SourceText withText(String page) {
        return text(LAST, SourceVersionState.APPROVED, "CH", LITTLE, List.of(page));
    }

    /**
     * The same version with the times, the number, the objects and the signature of another day.
     */
    static SourceText ofAnotherDay(SourceText text) {
        SourceVersion old = text.version();
        OfficialFile file = old.file().orElseThrow();
        OfficialText official = old.text().orElseThrow();
        SourceVersion version =
                new SourceVersion(
                        old.id(),
                        old.sourceId(),
                        old.number() + 1,
                        old.state(),
                        old.validity(),
                        Optional.of(
                                new OfficialFile(
                                        file.mediaType(),
                                        file.bytes(),
                                        file.sha256(),
                                        UUID.randomUUID())),
                        Optional.of(
                                new OfficialText(
                                        official.sha256(),
                                        official.pageCount(),
                                        UUID.randomUUID())),
                        Optional.of(new byte[64]),
                        Instant.EPOCH.plusSeconds(1),
                        Optional.of(Instant.EPOCH.plusSeconds(2)));
        return new SourceText(text.source(), version, text.pages());
    }

    private static SourceText text(
            UUID id,
            SourceVersionState state,
            String jurisdiction,
            Validity validity,
            List<String> pages) {
        SourceVersion version =
                new SourceVersion(
                        new SourceVersionId(id),
                        SOURCE,
                        1,
                        state,
                        validity,
                        Optional.of(
                                new OfficialFile(
                                        "application/pdf", 1, new byte[32], UUID.randomUUID())),
                        Optional.of(
                                new OfficialText(new byte[32], pages.size(), UUID.randomUUID())),
                        Optional.empty(),
                        Instant.EPOCH,
                        Optional.of(Instant.EPOCH));
        Source source =
                new Source(
                        SOURCE,
                        "TEST-publisher",
                        "TEST-title",
                        "https://test.invalid/a",
                        jurisdiction);
        return new SourceText(source, version, pages);
    }
}
