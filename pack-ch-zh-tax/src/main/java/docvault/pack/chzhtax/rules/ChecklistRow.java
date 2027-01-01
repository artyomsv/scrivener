package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.PersonFact;
import java.util.List;
import java.util.Set;

/**
 * One row of the checklist (docs/spec/07, section 8.2).
 *
 * @param id the short ID
 * @param need when a paper is expected
 * @param expected the roles whose paper is expected in each year. Empty for each other need
 * @param types the short IDs of the document types that belong to the row
 */
record ChecklistRow(String id, Per per, Need need, Set<String> expected, List<String> types) {

    /** When a paper is expected. A paper that is there is shown also without this. */
    enum Need {
        EACH_YEAR,

        /** If the year before has one of the same person and issuer. */
        AS_LAST_YEAR,

        /** For a child in the age range of the year. */
        CHILDCARE,

        /** An issuer of the year before that has no paper this year. */
        AGAIN,

        /** The year before has papers, but no return. */
        RETURN,

        /** The year before has a return, but no decision. */
        DECISION
    }

    /** What gets an item of its own. */
    enum Per {
        YEAR,
        PERSON,
        CHILD,
        ISSUER,
        PERSON_AND_ISSUER
    }

    private static final Set<String> ADULTS = Set.of("PRIMARY", "PARTNER");

    /** In the order of the list. */
    static final List<ChecklistRow> ALL =
            List.of(
                    eachYear("salary", Per.PERSON, ADULTS, "salary_certificate"),
                    row("salary_again", Per.PERSON_AND_ISSUER, Need.AGAIN, "salary_certificate"),
                    eachYear(
                            "bank",
                            Per.YEAR,
                            Set.of("PRIMARY"),
                            "bank_tax_statement",
                            "bank_interest_statement"),
                    row(
                            "bank_again",
                            Per.ISSUER,
                            Need.AGAIN,
                            "bank_tax_statement",
                            "bank_interest_statement"),
                    eachYear(
                            "premiums",
                            Per.PERSON,
                            Set.of("PRIMARY", "PARTNER", "CHILD"),
                            "health_premiums"),
                    asLastYear("health_costs", Per.YEAR, "health_costs_overview", "medical_bill"),
                    asLastYear("pillar3a", Per.PERSON_AND_ISSUER, "pillar3a_certificate"),
                    row("childcare", Per.CHILD, Need.CHILDCARE, "childcare_statement"),
                    asLastYear("family_allowance", Per.YEAR, "family_allowance"),
                    asLastYear("debt", Per.ISSUER, "debt_statement"),
                    asLastYear("life_insurance", Per.ISSUER, "life_insurance_value"),
                    asLastYear("donations", Per.YEAR, "donation_receipt"),
                    asLastYear("education", Per.YEAR, "education_cost"),
                    asLastYear("transport", Per.PERSON, "transport_pass"),
                    row("last_return", Per.YEAR, Need.RETURN, "filed_return"),
                    row("last_decision", Per.YEAR, Need.DECISION, "tax_decision"));

    ChecklistRow {
        expected = Set.copyOf(expected);
        types = List.copyOf(types);
    }

    private static ChecklistRow eachYear(
            String id, Per per, Set<String> expected, String... types) {
        return new ChecklistRow(id, per, Need.EACH_YEAR, expected, List.of(types));
    }

    private static ChecklistRow asLastYear(String id, Per per, String... types) {
        return row(id, per, Need.AS_LAST_YEAR, types);
    }

    private static ChecklistRow row(String id, Per per, Need need, String... types) {
        return new ChecklistRow(id, per, need, Set.of(), List.of(types));
    }

    /** Such a row has no item for a paper that is there. */
    boolean showsOnlyMissing() {
        return need == Need.AGAIN || need == Need.RETURN || need == Need.DECISION;
    }

    boolean isOf(DocumentFact paper) {
        return types.stream().anyMatch(type -> PaperPart.isOf(paper, type));
    }

    /** Nobody has a paper of a year before the own birth. */
    boolean isExpectedOf(PersonFact person, int year) {
        return expected.contains(person.role())
                && person.birthYear().filter(born -> born > year).isEmpty();
    }

    boolean hasPersons() {
        return per == Per.PERSON || per == Per.CHILD || per == Per.PERSON_AND_ISSUER;
    }

    boolean hasIssuers() {
        return per == Per.ISSUER || per == Per.PERSON_AND_ISSUER;
    }

    /**
     * True if the name of the issuer decides which paper is missing: here, or in another row of the
     * same papers.
     */
    boolean needsIssuers() {
        return ALL.stream()
                .filter(ChecklistRow::hasIssuers)
                .anyMatch(row -> row.types().stream().anyMatch(types::contains));
    }
}
