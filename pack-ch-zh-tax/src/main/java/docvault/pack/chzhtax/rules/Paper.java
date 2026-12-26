package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * A value of a paper that goes to a line.
 *
 * @param type the short ID of the document type
 * @param field the short ID of the field
 * @param choices all of them must fit
 */
record Paper(String type, String field, List<Choice> choices) {

    private static final String PACK = "ch-zh-tax.";

    /** Without one of these, the line would leave out the paper in silence (docs/spec/07, 10.3). */
    private static final Set<String> NEEDED =
            Set.of(
                    "salary_certificate.net_salary",
                    "daily_allowance.amount",
                    "family_allowance.amount",
                    "education_cost.amount",
                    "education_cost.paid_by_others",
                    "health_costs_overview.own_share_total",
                    "medical_bill.amount_total",
                    "medical_bill.amount_reimbursed",
                    "donation_receipt.amount",
                    "pension_fund_purchase.amount");

    Paper {
        choices = List.copyOf(choices);
    }

    boolean isOf(DocumentFact document) {
        return document.documentTypeId().equals(PACK + type);
    }

    List<ValueFact> values(DocumentFact document) {
        return values(document, field);
    }

    static List<ValueFact> values(DocumentFact document, String field) {
        return document.values().stream().filter(value -> isField(value, field)).toList();
    }

    static boolean isField(ValueFact value, String field) {
        return value.fieldId().equals(PACK + field);
    }

    /** A certificate of pillar 3a has at least one of its two amounts. */
    boolean isNeeded(DocumentFact document) {
        return (NEEDED.contains(type + "." + field)
                        && !(Fault.is("overview") && field.equals("own_share_total")))
                || (type.equals("pillar3a_certificate")
                        && field.equals("paid_ordinary")
                        && values(document, "paid_purchase").isEmpty());
    }

    /** Rule C03: a parent gets the allowance, also if the paper names a child at the amount. */
    boolean isForChildren() {
        return type.equals("family_allowance");
    }

    Match match(DocumentFact document, Match owner) {
        Set<Match> all = EnumSet.of(owner);
        choices.forEach(choice -> all.add(choice.match(document)));
        if (all.contains(Match.NO)) {
            return Match.NO;
        }
        return all.contains(Match.OPEN) ? Match.OPEN : Match.YES;
    }

    /**
     * Another field of the same paper decides about the line.
     *
     * @param words the words that send the value to this line
     * @param others all other words of the field
     */
    record Choice(String field, List<String> words, List<String> others) {

        static Choice yes(String field) {
            return new Choice(field, List.of("true"), List.of("false"));
        }

        static Choice no(String field) {
            return new Choice(field, List.of("false"), List.of("true"));
        }

        /** The other line of the two that share the field. */
        Choice opposite() {
            return new Choice(field, /* words= */ others, /* others= */ words);
        }

        List<ValueFact> values(DocumentFact document) {
            return Paper.values(document, field);
        }

        /** What nobody checked sends the value nowhere else: the line then says "check". */
        Match match(DocumentFact document) {
            List<ValueFact> found = values(document);
            if (found.size() != 1) {
                return Match.OPEN;
            }
            ValueFact only = found.getFirst();
            if (only.state() != ValueState.CHECKED || words.contains(only.text())) {
                return Match.YES;
            }
            return others.contains(only.text()) ? Match.NO : Match.OPEN;
        }
    }
}
