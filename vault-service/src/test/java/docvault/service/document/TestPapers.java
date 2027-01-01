package docvault.service.document;

import docvault.pack.api.ValueState;
import docvault.pack.api.ValueType;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.search.CatalogueEntry;
import docvault.service.search.CatalogueEntry.Attribute;
import docvault.service.search.CatalogueEntry.Duplicate;
import docvault.service.search.CatalogueEntry.Value;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/** Made-up entries of the catalogue for the tests of the facts. */
final class TestPapers {

    private TestPapers() {}

    static UUID id(int number) {
        return UUID.fromString("00000000-0000-4000-8000-%012d".formatted(number));
    }

    static Value value(int number, ValueState state, boolean dismissed) {
        return value(number, state, dismissed, false, Optional.empty());
    }

    /** A checked value with an open question about a newer reading. */
    static Value differing(int number) {
        return value(number, ValueState.CHECKED, false, true, Optional.empty());
    }

    static Value ofPerson(int number, int person) {
        return value(number, ValueState.CHECKED, false, false, Optional.of(id(person)));
    }

    private static Value value(
            int number,
            ValueState state,
            boolean dismissed,
            boolean differs,
            Optional<UUID> person) {
        return new Value(
                id(number),
                "TEST-field",
                ValueType.TEXT,
                "TEST-text",
                Optional.empty(),
                state,
                dismissed,
                differs,
                person,
                Optional.empty());
    }

    /**
     * A paper of 1970 and of the person 1. All its properties are checked until a test says
     * something else.
     */
    // holds content
    record Paper(
            int number,
            Optional<Attribute<String>> type,
            Optional<Attribute<Integer>> year,
            Optional<Attribute<UUID>> person,
            ReadingState reading,
            Optional<Duplicate> duplicate,
            List<Value> values,
            long uploadedAt) {

        Paper(int number) {
            this(
                    number,
                    found("TEST-type", ValueState.CHECKED),
                    found(1970, ValueState.CHECKED),
                    found(id(1), ValueState.CHECKED),
                    ReadingState.READ,
                    Optional.empty(),
                    List.of(),
                    0);
        }

        Paper type(ValueState state) {
            return withType(found("TEST-type", state));
        }

        /** Empty when no reading said anything. */
        Paper withoutType(Optional<ValueState> state) {
            return withType(state.map(known -> new Attribute<>(Optional.empty(), known, false)));
        }

        private Paper withType(Optional<Attribute<String>> next) {
            return new Paper(number, next, year, person, reading, duplicate, values, uploadedAt);
        }

        Paper year(int next, ValueState state) {
            return withYear(found(next, state));
        }

        /** Empty when no reading said anything. */
        Paper withoutYear(Optional<ValueState> state) {
            return withYear(state.map(known -> new Attribute<>(Optional.empty(), known, false)));
        }

        private Paper withYear(Optional<Attribute<Integer>> next) {
            return new Paper(number, type, next, person, reading, duplicate, values, uploadedAt);
        }

        /** A checked year with an open question about a newer reading. */
        Paper differingYear() {
            return withYear(
                    Optional.of(new Attribute<>(Optional.of(1970), ValueState.CHECKED, true)));
        }

        /** A person said that it has no year, and a newer reading says something else. */
        Paper differingNoYear() {
            return withYear(
                    Optional.of(new Attribute<>(Optional.empty(), ValueState.CHECKED, true)));
        }

        Paper differingType() {
            return withType(
                    Optional.of(
                            new Attribute<>(Optional.of("TEST-type"), ValueState.CHECKED, true)));
        }

        Paper differingPerson() {
            return withPerson(
                    Optional.of(new Attribute<>(Optional.of(id(1)), ValueState.CHECKED, true)));
        }

        Paper ofPerson(int person) {
            return withPerson(found(id(person), ValueState.CHECKED));
        }

        Paper uploadedAt(long second) {
            return new Paper(number, type, year, person, reading, duplicate, values, second);
        }

        Paper person(ValueState state) {
            return withPerson(found(id(1), state));
        }

        Paper withoutPerson(Optional<ValueState> state) {
            return withPerson(state.map(known -> new Attribute<>(Optional.empty(), known, false)));
        }

        private Paper withPerson(Optional<Attribute<UUID>> next) {
            return new Paper(number, type, year, next, reading, duplicate, values, uploadedAt);
        }

        Paper reading(ReadingState next) {
            return new Paper(number, type, year, person, next, duplicate, values, uploadedAt);
        }

        Paper duplicateOf(int other, Optional<Duplicate.Decision> decision) {
            Duplicate mark =
                    new Duplicate(Duplicate.Kind.SAME_PAPER, new DocumentId(id(other)), decision);
            return new Paper(
                    number, type, year, person, reading, Optional.of(mark), values, uploadedAt);
        }

        Paper with(Value value) {
            List<Value> all = Stream.concat(values.stream(), Stream.of(value)).toList();
            return new Paper(number, type, year, person, reading, duplicate, all, uploadedAt);
        }

        CatalogueEntry entry() {
            return entryOf(found("TEST-issuer", ValueState.MACHINE));
        }

        /** Empty when no reading said anything about the issuer. */
        CatalogueEntry entryOf(Optional<Attribute<String>> issuer) {
            return new CatalogueEntry(
                    new DocumentId(id(number)),
                    1,
                    new UploadId(id(number + 100)),
                    1,
                    Optional.of(1),
                    Optional.of(1),
                    Optional.of(1),
                    "TEST-name",
                    type,
                    year,
                    person,
                    issuer,
                    values,
                    reading,
                    Optional.empty(),
                    Optional.empty(),
                    Instant.ofEpochSecond(uploadedAt),
                    duplicate,
                    Optional.empty(),
                    ReviewState.TO_CHECK);
        }

        private static <T> Optional<Attribute<T>> found(T value, ValueState state) {
            return Optional.of(new Attribute<>(Optional.of(value), state, false));
        }

        @Override
        public String toString() {
            return "Paper[" + number + "]";
        }
    }
}
