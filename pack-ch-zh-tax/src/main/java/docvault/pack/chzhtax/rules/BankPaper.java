package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.ValueFact;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** How the amounts of a bank paper come into the forms 340 and 355 (docs/spec/07, 13.1). */
enum BankPaper {
    /** An eSteuerauszug. ZHprivateTax reads the PDF, so nobody types its lines. */
    IMPORT,
    /** A tax statement without barcode pages. The total of the depot is enough. */
    DEPOT_TOTAL,
    ACCOUNT,
    /** Nobody knows if ZHprivateTax can read it, so the user could type and import the same. */
    UNCLEAR,
    /** Not a paper of the form 340. */
    OTHER;

    static final String FIELD = "e_statement";

    static BankPaper of(DocumentFact document) {
        if (PaperPart.isOf(document, "bank_interest_statement")) {
            return ACCOUNT;
        }
        if (!PaperPart.isOf(document, "bank_tax_statement")) {
            return OTHER;
        }
        List<ValueFact> words = Paper.values(document, FIELD);
        if (words.size() != 1 || !StepCheck.areChecked(words)) {
            return UNCLEAR;
        }
        return switch (words.getFirst().text()) {
            case "true" -> IMPORT;
            case "false" -> DEPOT_TOTAL;
            default -> UNCLEAR;
        };
    }

    /** What the user does with an amount that is clear. */
    Optional<String> note(ListColumn column) {
        if (column == ListColumn.DEBT) {
            return this == IMPORT ? Optional.of(BankTexts.IMPORTED_DEBT) : Optional.empty();
        }
        return switch (this) {
            case IMPORT -> Optional.of(BankTexts.IMPORT);
            case DEPOT_TOTAL -> Optional.of(BankTexts.DEPOT_TOTAL);
            case ACCOUNT -> Optional.of(BankTexts.ACCOUNT);
            case UNCLEAR, OTHER -> Optional.empty();
        };
    }

    /** The import can bring the costs of asset management too. They must not count twice. */
    static Optional<String> costDoubt(List<DocumentFact> statements) {
        List<BankPaper> kinds = statements.stream().map(BankPaper::of).toList();
        if (!Fault.is("unclear_costs") && kinds.contains(UNCLEAR)) {
            return Optional.of(BankTexts.UNCLEAR);
        }
        return kinds.contains(IMPORT) && !Fault.is("imported_costs")
                ? Optional.of(BankTexts.IMPORTED_COSTS)
                : Optional.empty();
    }

    /** Only a line that would be ready is a line to import. The debts have no such state. */
    GuideFieldState state(ListColumn column, GuideFieldState typed) {
        Set<ListColumn> imported =
                Set.of(ListColumn.TAX_VALUE, ListColumn.INCOME_A, ListColumn.INCOME_B);
        return this == IMPORT && imported.contains(column) && typed == GuideFieldState.READY
                ? GuideFieldState.IMPORT_IN_FORM
                : typed;
    }
}
