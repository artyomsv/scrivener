package docvault.service.content;

import docvault.pack.api.Guide;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.GuideSection;
import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.Step;
import docvault.service.period.FrozenFilingContentV1;
import docvault.service.period.FrozenFilingContentV1.NamedEntry;
import docvault.service.period.FrozenFilingContentV1.Paper;
import docvault.service.period.FrozenFilingContentV1.PaperList;
import docvault.service.period.FrozenFilingContentV1.Person;
import docvault.service.period.FrozenFilingContentV1.UsedConstant;
import docvault.service.period.FrozenFilingContentV1.UsedValue;
import docvault.service.period.FrozenListRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** A frozen copy with a value in each field, as in testdata/formats/frozen_filing/v1.bin. */
public final class TestFrozenFiling {

    private static final Money AMOUNT = new Money(new BigDecimal("0.01"), "CHF");

    private static final Step STEP =
            new Step(
                    "TEST-pack.step.a",
                    "TEST-operation",
                    List.of(
                            new Operand(
                                    Optional.of(TestContents.id(5)),
                                    Optional.empty(),
                                    Optional.empty(),
                                    Optional.of(AMOUNT),
                                    Optional.empty()),
                            new Operand(
                                    Optional.empty(),
                                    Optional.of("TEST-pack.const.a"),
                                    Optional.empty(),
                                    Optional.empty(),
                                    Optional.of(new BigDecimal("1.5"))),
                            new Operand(
                                    Optional.empty(),
                                    Optional.empty(),
                                    Optional.of("TEST-pack.own.a"),
                                    Optional.of(AMOUNT),
                                    Optional.empty())),
                    AMOUNT);

    private static final Guide GUIDE =
            new Guide(
                    "TEST-pack.form",
                    List.of(
                            new GuideSection(
                                    "TEST-pack.section.a",
                                    "TEST-pack.section.a.name",
                                    "TEST-section",
                                    List.of(
                                            new GuideField(
                                                    "TEST-pack.line.a",
                                                    "TEST-pack.line.a.name",
                                                    "TEST-line-Ä",
                                                    GuideFieldState.READY,
                                                    Optional.of(AMOUNT),
                                                    Optional.of("TEST-text"),
                                                    List.of(STEP),
                                                    List.of(TestContents.id(5)),
                                                    List.of("TEST-pack.source.a"),
                                                    Optional.of("TEST-pack.note.a"))))));

    private static final UsedValue VALUE =
            new UsedValue(
                    TestContents.id(5),
                    2,
                    "TEST-value",
                    TestContents.id(6),
                    "TEST-letter.pdf",
                    Optional.of(
                            new Place(
                                    1,
                                    List.of(
                                            BigDecimal.ZERO,
                                            new BigDecimal("0.25"),
                                            new BigDecimal("0.5"),
                                            BigDecimal.ONE))),
                    "TEST-0.01",
                    Optional.of(AMOUNT));

    /** One row of a paper, and one that a person typed. */
    private static final PaperList LIST =
            new PaperList(
                    "TEST-pack.att.a",
                    "TEST-list",
                    Optional.of(AMOUNT),
                    List.of(
                            new FrozenListRow(
                                    Optional.of(LocalDate.EPOCH),
                                    Optional.of("TEST-receiver"),
                                    Optional.empty(),
                                    Optional.of(AMOUNT),
                                    Optional.of(TestContents.id(6)),
                                    Optional.of("TEST-letter.pdf"),
                                    List.of(TestContents.id(5))),
                            new FrozenListRow(
                                    Optional.empty(),
                                    Optional.empty(),
                                    Optional.of("TEST-row"),
                                    Optional.empty(),
                                    Optional.empty(),
                                    Optional.empty(),
                                    List.of())));

    public static final FrozenFilingContentV1 CONTENT =
            new FrozenFilingContentV1(
                    TestContents.id(12),
                    1970,
                    "TEST-pack",
                    "TEST-version",
                    Optional.of(TestContents.id(9)),
                    List.of(TestContents.id(10)),
                    LocalDate.EPOCH,
                    Optional.of(TestContents.id(11)),
                    List.of(new Person(TestContents.id(7), "TEST-A", "PRIMARY")),
                    GUIDE,
                    Map.of("TEST-pack.form", "TEST-form", "TEST-pack.step.a", "TEST-step"),
                    List.of(VALUE),
                    List.of(
                            new UsedConstant(
                                    "TEST-pack.const.a",
                                    "1.5",
                                    Optional.of(TestContents.id(10)),
                                    "TEST-place")),
                    List.of(
                            new NamedEntry(
                                    "TEST-pack.own.a",
                                    "TEST-entry",
                                    Optional.of(AMOUNT),
                                    Optional.empty(),
                                    Optional.of("TEST-note")),
                            new NamedEntry(
                                    "TEST-pack.own.b",
                                    "TEST-entry",
                                    Optional.empty(),
                                    Optional.of("TEST-text"),
                                    Optional.empty())),
                    List.of(
                            new Paper(
                                    "TEST-pack.att.b",
                                    "TEST-paper",
                                    TestContents.id(6),
                                    "TEST-letter.pdf",
                                    1,
                                    2,
                                    "00".repeat(32))),
                    List.of(LIST));

    private TestFrozenFiling() {}

    /** The same copy for another return. */
    public static FrozenFilingContentV1 of(UUID filing) {
        return new FrozenFilingContentV1(
                filing,
                CONTENT.year(),
                CONTENT.packId(),
                CONTENT.packVersion(),
                CONTENT.corpusReleaseId(),
                CONTENT.sourceVersionIds(),
                CONTENT.filedOn(),
                CONTENT.receiptDocumentId(),
                CONTENT.persons(),
                CONTENT.guide(),
                CONTENT.texts(),
                CONTENT.values(),
                CONTENT.constants(),
                CONTENT.ownEntries(),
                CONTENT.attachments(),
                CONTENT.lists());
    }
}
