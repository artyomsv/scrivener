package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** The own entries of a return by their short ID. A text that nobody can read is no answer. */
final class OwnAnswers {

    private final Map<String, OwnEntry> entries;
    private final List<UUID> adults;

    /**
     * @param adults the persons that the own entry person1 can name
     */
    OwnAnswers(List<OwnEntry> entries, List<UUID> adults) {
        this.entries =
                entries.stream()
                        .collect(Collectors.toMap(OwnAnswers::shortId, Function.identity()));
        this.adults = List.copyOf(adults);
    }

    /** Also if nobody can read it. */
    boolean isGiven(String shortId) {
        return entries.containsKey(shortId);
    }

    boolean isAnswered(String shortId) {
        return amount(shortId).isPresent() || text(shortId).isPresent();
    }

    Optional<Money> amount(String shortId) {
        return Optional.ofNullable(entries.get(shortId)).flatMap(OwnEntry::amount);
    }

    Optional<String> text(String shortId) {
        OwnKind kind = OwnForms.QUESTIONS.getOrDefault(shortId, OwnKind.MONEY);
        return Optional.ofNullable(entries.get(shortId))
                .flatMap(OwnEntry::text)
                .filter(kind::reads)
                .filter(text -> kind != OwnKind.PERSON || personOf(text).isPresent());
    }

    boolean says(String shortId, String answer) {
        return text(shortId).filter(answer::equals).isPresent();
    }

    Optional<UUID> person1() {
        return text("person1").flatMap(this::personOf);
    }

    private Optional<UUID> personOf(String text) {
        return adults.stream().filter(adult -> adult.toString().equals(text)).findFirst();
    }

    private static String shortId(OwnEntry entry) {
        return entry.fieldId().substring(OwnForms.PREFIX.length());
    }
}
