package docvault.service.document;

import docvault.pack.api.Money;
import docvault.pack.api.Step;
import docvault.pack.api.ValueState;
import docvault.pack.api.ValueType;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * All values of one document (part 02, section 9; part 05, section 9.1).
 *
 * @param documentId the document of the values. The readable column of the row must name the same
 *     one, else somebody could give the values of one document to another one
 * @param packId the pack that names the fields
 * @param instructionsVersion of the reading instructions
 * @param modelName the model that read the values
 * @param jobId the job that read them
 */
// holds content
public record ValueSetContentV1(
        UUID documentId,
        String packId,
        String packVersion,
        Optional<String> instructionsVersion,
        Optional<String> modelName,
        Optional<UUID> jobId,
        List<Value> values) {

    /** Who gave the value. */
    public enum Origin {
        EXTRACT,
        STATEMENT_IMPORT,
        PERSON,
        CALCULATION
    }

    /**
     * One value. An ID stays the same over all versions.
     *
     * @param text the normal form (part 05, section 9.2)
     * @param quote exactly as on the paper
     * @param personId the person that is named at the value, also if it is the one of the document.
     *     Empty if nobody named one: then the person of the document counts
     * @param row groups the values of one line of the paper
     * @param confidence from 0 to 100
     * @param dismissed a wrong value that nothing uses
     * @param machine what the reading gave before a correction
     * @param differs a newer reading that is not equal
     * @param steps only for a calculated value
     * @param checkedBy the "sub" of the person
     */
    // holds content
    public record Value(
            UUID valueId,
            String fieldId,
            ValueType type,
            String text,
            Optional<Money> money,
            Optional<String> quote,
            Optional<Place> place,
            Optional<UUID> personId,
            Optional<Integer> row,
            ValueState state,
            Origin origin,
            Optional<Integer> confidence,
            boolean corrected,
            boolean dismissed,
            Optional<Reading> machine,
            Optional<NewerReading> differs,
            Optional<List<Step>> steps,
            Optional<Instant> checkedAt,
            Optional<String> checkedBy) {

        public Value {
            Objects.requireNonNull(valueId);
            Objects.requireNonNull(fieldId);
            Objects.requireNonNull(type);
            Objects.requireNonNull(text);
            Objects.requireNonNull(money);
            Objects.requireNonNull(quote);
            Objects.requireNonNull(place);
            Objects.requireNonNull(personId);
            Objects.requireNonNull(row);
            Objects.requireNonNull(state);
            Objects.requireNonNull(origin);
            Objects.requireNonNull(machine);
            Objects.requireNonNull(differs);
            steps = steps.map(List::copyOf);
            check(money.isEmpty() || type == ValueType.MONEY, "money");
            check(confidence.stream().allMatch(number -> number >= 0 && number <= 100), "range");
            check(steps.isEmpty() || state == ValueState.CALCULATED, "steps");
            check(checkedAt.isPresent() == (state == ValueState.CHECKED), "checkedAt");
            check(checkedBy.isPresent() == checkedAt.isPresent(), "checkedBy");
        }

        /** The text names only the field. */
        private static void check(boolean right, String field) {
            if (!right) {
                throw new IllegalArgumentException("not a value: " + field);
            }
        }

        @Override
        public String toString() {
            return "Value[" + valueId + "]";
        }
    }

    /** What a reading found on the paper. */
    // holds content
    public record Reading(
            String text, Optional<Money> money, Optional<String> quote, Optional<Place> place) {

        public Reading {
            Objects.requireNonNull(text);
            Objects.requireNonNull(money);
            Objects.requireNonNull(quote);
            Objects.requireNonNull(place);
        }

        @Override
        public String toString() {
            return "Reading[]";
        }
    }

    /** A reading that came after the person had checked the value. */
    // holds content
    public record NewerReading(
            String text,
            Optional<Money> money,
            Optional<String> quote,
            Optional<Place> place,
            Instant readAt) {

        public NewerReading {
            Objects.requireNonNull(text);
            Objects.requireNonNull(money);
            Objects.requireNonNull(quote);
            Objects.requireNonNull(place);
            Objects.requireNonNull(readAt);
        }

        @Override
        public String toString() {
            return "NewerReading[]";
        }
    }

    public ValueSetContentV1 {
        Objects.requireNonNull(documentId);
        Objects.requireNonNull(packId);
        Objects.requireNonNull(packVersion);
        Objects.requireNonNull(instructionsVersion);
        Objects.requireNonNull(modelName);
        Objects.requireNonNull(jobId);
        values = List.copyOf(values);
        if (values.stream().map(Value::valueId).distinct().count() != values.size()) {
            throw new IllegalArgumentException("two values with one ID");
        }
    }

    @Override
    public String toString() {
        return "ValueSetContentV1[values " + values.size() + "]";
    }
}
