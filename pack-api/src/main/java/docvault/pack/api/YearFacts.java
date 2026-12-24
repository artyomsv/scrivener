package docvault.pack.api;

import java.util.List;

/** All that a pack gets to know about one year. */
// holds content
public record YearFacts(int year, List<PersonFact> persons, List<DocumentFact> documents) {

    public YearFacts {
        persons = List.copyOf(persons);
        documents = List.copyOf(documents);
        Rules.check(year >= 1900 && year <= 2100, "year is not from 1900 to 2100");
    }

    @Override
    public String toString() {
        return "YearFacts[persons " + persons.size() + ", documents " + documents.size() + "]";
    }
}
