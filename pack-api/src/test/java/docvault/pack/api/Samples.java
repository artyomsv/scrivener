package docvault.pack.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** One made-up object of each record. Each text starts with the leak marker. */
final class Samples {

    static final String MARK = "CANARY-";
    static final UUID ID = new UUID(0x4000L, 0x8000000000000001L);

    static final Money MONEY = new Money(new BigDecimal("0.01"), "CHF");
    static final Operand OPERAND =
            new Operand(
                    Optional.of(ID),
                    Optional.of(MARK),
                    Optional.of(MARK),
                    Optional.of(MONEY),
                    Optional.empty());
    static final Step STEP = new Step(MARK, MARK, List.of(OPERAND), MONEY);
    static final PersonFact PERSON = new PersonFact(ID, "PRIMARY", Optional.of(1970));
    static final ValueFact VALUE = value(ValueType.MONEY, Optional.of(MONEY));
    static final DocumentFact DOCUMENT =
            new DocumentFact(ID, MARK, Optional.of(ID), Optional.of(MARK), true, List.of(VALUE));
    static final OverviewSection OVERVIEW_SECTION =
            new OverviewSection(MARK, MARK, Optional.of(MONEY), List.of(ID));
    static final GuideField GUIDE_FIELD =
            new GuideField(
                    MARK,
                    MARK,
                    MARK,
                    GuideFieldState.READY,
                    Optional.of(MONEY),
                    Optional.of(MARK),
                    List.of(STEP),
                    List.of(ID),
                    List.of(MARK),
                    Optional.of(MARK));
    static final GuideSection GUIDE_SECTION =
            new GuideSection(MARK, MARK, MARK, List.of(GUIDE_FIELD));

    static final ListRow LIST_ROW =
            new ListRow(
                    Optional.of(LocalDate.EPOCH),
                    Optional.of(MARK),
                    Optional.empty(),
                    Optional.of(MONEY),
                    Optional.of(ID),
                    List.of(ID),
                    true);

    /** Records with data of the user, and what their toString() may show. */
    static final Map<Record, String> CONTENT =
            Map.ofEntries(
                    Map.entry(MONEY, "Money[]"),
                    Map.entry(OPERAND, "Operand[]"),
                    Map.entry(STEP, "Step[operands 1]"),
                    Map.entry(PERSON, "PersonFact[" + ID + "]"),
                    Map.entry(VALUE, "ValueFact[" + ID + "]"),
                    Map.entry(DOCUMENT, "DocumentFact[" + ID + ", values 1]"),
                    Map.entry(
                            new YearFacts(1970, List.of(PERSON), List.of(DOCUMENT)),
                            "YearFacts[persons 1, documents 1]"),
                    Map.entry(
                            new CalculatedValue(ID, MARK, MONEY, List.of(STEP)),
                            "CalculatedValue[" + ID + ", steps 1]"),
                    Map.entry(
                            new ChecklistItem(
                                    MARK,
                                    MARK,
                                    ItemState.PRESENT,
                                    List.of(ID),
                                    true,
                                    Optional.of(ID),
                                    Optional.of(MARK)),
                            "ChecklistItem[documents 1]"),
                    Map.entry(OVERVIEW_SECTION, "OverviewSection[values 1]"),
                    Map.entry(new Overview(List.of(OVERVIEW_SECTION), 1), "Overview[sections 1]"),
                    Map.entry(
                            new Finding(MARK, "LARGE_CHANGE", MARK, List.of(ID), List.of(ID)),
                            "Finding[values 1, documents 1]"),
                    Map.entry(GUIDE_FIELD, "GuideField[steps 1, values 1]"),
                    Map.entry(GUIDE_SECTION, "GuideSection[fields 1]"),
                    Map.entry(new Guide(MARK, List.of(GUIDE_SECTION)), "Guide[sections 1]"),
                    Map.entry(
                            new OwnEntry(
                                    MARK, Optional.of(MONEY), Optional.of(MARK), Optional.of(MARK)),
                            "OwnEntry[]"),
                    Map.entry(
                            new Attachment(MARK, MARK, List.of(ID), true, List.of(LIST_ROW)),
                            "Attachment[documents 1, rows 1]"),
                    Map.entry(LIST_ROW, "ListRow[values 1]"));

    /** Records that hold only fixed texts of the pack. */
    static final List<Record> DEFINITIONS =
            List.of(
                    new PackInfo(MARK, MARK, MARK, "CHF", List.of("de"), List.of(MARK)),
                    new DocumentTypeDef(MARK, MARK, MARK, List.of(MARK), List.of(MARK)),
                    new FieldDef(MARK, MARK, MARK, ValueType.MONEY, true, false),
                    new ConstantDef(MARK, MARK, MARK),
                    new OwnEntryDef(MARK, MARK, true),
                    new SplitDef(MARK, MARK),
                    new ExtractionDef(MARK, MARK, MARK, false),
                    new AgentDef(MARK, MARK, List.of(MARK)),
                    new SourceNeed(MARK, MARK, MARK, MARK, 1970, Optional.of(1970)),
                    new StatementImportDef(MARK, List.of(MARK), Map.of(MARK, MARK)));

    private Samples() {}

    static ValueFact value(ValueType type, Optional<Money> money) {
        return new ValueFact(
                ID, MARK, type, MARK, money, ValueState.MACHINE, Optional.of(ID), Optional.of(1));
    }
}
