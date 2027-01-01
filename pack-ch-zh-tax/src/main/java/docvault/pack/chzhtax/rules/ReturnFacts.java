package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** What a formula asks about the papers and the own entries of one return. */
final class ReturnFacts {

    private final YearFacts facts;
    private final OwnAnswers answers;
    private final Household household;

    ReturnFacts(YearFacts facts, List<OwnEntry> entries) {
        List<UUID> adults = Household.adults(facts);
        this.facts = facts;
        this.answers = new OwnAnswers(entries, adults);
        this.household = new Household(adults, answers.person1());
    }

    OwnAnswers answers() {
        return answers;
    }

    YearFacts facts() {
        return facts;
    }

    int year() {
        return facts.year();
    }

    List<DocumentFact> papers(String type) {
        return facts.documents().stream()
                .filter(document -> document.documentTypeId().equals("ch-zh-tax." + type))
                .toList();
    }

    /** Also a paper that does not say whose it is. */
    List<DocumentFact> papers(Who who, String type) {
        return papers(type).stream()
                .filter(document -> household.owns(who, document) != Match.NO)
                .toList();
    }

    /** Also the values of a paper that does not say whose it is. */
    List<ValueFact> values(Who who, String type, String field) {
        return papers(type).stream()
                .flatMap(document -> values(who, document, field).stream())
                .toList();
    }

    List<ValueFact> values(Who who, DocumentFact document, String field) {
        return document.values().stream()
                .filter(value -> value.fieldId().equals("ch-zh-tax." + field))
                .filter(value -> household.owns(who, document, value) != Match.NO)
                .toList();
    }

    /** False only if the papers name two different persons of the return. */
    boolean canBeOfOnePerson(
            DocumentFact first, ValueFact firstValue, DocumentFact second, ValueFact secondValue) {
        Optional<UUID> one = adult(first, firstValue);
        Optional<UUID> two = adult(second, secondValue);
        return one.isEmpty() || two.isEmpty() || one.equals(two);
    }

    private Optional<UUID> adult(DocumentFact document, ValueFact value) {
        return value.personId().or(document::personId).filter(household.adults()::contains);
    }

    static boolean areUsable(List<ValueFact> values) {
        return values.stream().map(ValueFact::money).allMatch(Steps::isUsable);
    }

    /** Also true for an amount that nobody can read: it can be more than 0. */
    static boolean isMoreThanZero(ValueFact value) {
        return value.money().map(Money::amount).map(BigDecimal::signum).orElse(1) != 0;
    }
}
