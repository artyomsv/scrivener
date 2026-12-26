package docvault.pack.chzhtax.rules;

import docvault.pack.api.PersonFact;
import java.util.List;
import java.util.Set;

/**
 * One row of the checklist (docs/spec/07, section 8.2).
 *
 * @param id the short ID
 * @param expected the roles whose paper is expected in each year. Without one, the row shows only
 *     papers that are there
 * @param types the short IDs of the document types that belong to the row
 */
record ChecklistRow(String id, Per per, Set<String> expected, List<String> types) {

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
                    new ChecklistRow("salary", Per.PERSON, ADULTS, List.of("salary_certificate")),
                    new ChecklistRow(
                            "bank",
                            Per.YEAR,
                            Set.of("PRIMARY"),
                            List.of("bank_tax_statement", "bank_interest_statement")),
                    new ChecklistRow(
                            "premiums",
                            Per.PERSON,
                            Set.of("PRIMARY", "PARTNER", "CHILD", "OTHER"),
                            List.of("health_premiums")),
                    onlyIfThere("health_costs", Per.YEAR, "health_costs_overview", "medical_bill"),
                    onlyIfThere("pillar3a", Per.PERSON_AND_ISSUER, "pillar3a_certificate"),
                    onlyIfThere("childcare", Per.CHILD, "childcare_statement"),
                    onlyIfThere("family_allowance", Per.YEAR, "family_allowance"),
                    onlyIfThere("debt", Per.ISSUER, "debt_statement"),
                    onlyIfThere("life_insurance", Per.ISSUER, "life_insurance_value"),
                    onlyIfThere("donations", Per.YEAR, "donation_receipt"),
                    onlyIfThere("education", Per.YEAR, "education_cost"),
                    onlyIfThere("transport", Per.PERSON, "transport_pass"));

    ChecklistRow {
        expected = Set.copyOf(expected);
        types = List.copyOf(types);
    }

    private static ChecklistRow onlyIfThere(String id, Per per, String... types) {
        return new ChecklistRow(id, per, Set.of(), List.of(types));
    }

    /** Nobody has a paper of a year before the own birth. */
    boolean isExpectedOf(PersonFact person, int year) {
        return expected.contains(person.role())
                && person.birthYear().filter(born -> born > year + 1).isEmpty();
    }

    boolean hasPersons() {
        return per == Per.PERSON || per == Per.CHILD || per == Per.PERSON_AND_ISSUER;
    }

    boolean hasIssuers() {
        return per == Per.ISSUER || per == Per.PERSON_AND_ISSUER;
    }
}
