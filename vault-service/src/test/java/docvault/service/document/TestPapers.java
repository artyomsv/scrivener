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
        return new Value(
                id(number),
                "TEST-field",
                ValueType.TEXT,
                "TEST-text",
                Optional.empty(),
                state,
                dismissed,
                Optional.empty(),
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
            List<Value> values) {

        Paper(int number) {
            this(
                    number,
                    found("TEST-type", ValueState.CHECKED),
                    found(1970, ValueState.CHECKED),
                    found(id(1), ValueState.CHECKED),
                    ReadingState.READ,
                    Optional.empty(),
                    List.of());
        }

        Paper type(ValueState state) {
            return withType(found("TEST-type", state));
        }

        /** Empty when no reading said anything. */
        Paper withoutType(Optional<ValueState> state) {
            return withType(state.map(known -> new Attribute<>(Optional.empty(), known)));
        }

        private Paper withType(Optional<Attribute<String>> next) {
            return new Paper(number, next, year, person, reading, duplicate, values);
        }

        Paper year(int next, ValueState state) {
            return withYear(found(next, state));
        }

        Paper withoutYear() {
            return withYear(Optional.of(new Attribute<>(Optional.empty(), ValueState.CHECKED)));
        }

        private Paper withYear(Optional<Attribute<Integer>> next) {
            return new Paper(number, type, next, person, reading, duplicate, values);
        }

        Paper person(ValueState state) {
            return withPerson(found(id(1), state));
        }

        Paper withoutPerson(Optional<ValueState> state) {
            return withPerson(state.map(known -> new Attribute<>(Optional.empty(), known)));
        }

        private Paper withPerson(Optional<Attribute<UUID>> next) {
            return new Paper(number, type, year, next, reading, duplicate, values);
        }

        Paper reading(ReadingState next) {
            return new Paper(number, type, year, person, next, duplicate, values);
        }

        Paper duplicateOf(int other, Optional<Duplicate.Decision> decision) {
            Duplicate mark =
                    new Duplicate(Duplicate.Kind.SAME_PAPER, new DocumentId(id(other)), decision);
            return new Paper(number, type, year, person, reading, Optional.of(mark), values);
        }

        Paper with(Value value) {
            List<Value> all = Stream.concat(values.stream(), Stream.of(value)).toList();
            return new Paper(number, type, year, person, reading, duplicate, all);
        }

        CatalogueEntry entry() {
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
                    found("TEST-issuer", ValueState.MACHINE),
                    values,
                    reading,
                    Optional.empty(),
                    Optional.empty(),
                    Instant.EPOCH,
                    duplicate,
                    Optional.empty(),
                    ReviewState.TO_CHECK);
        }

        private static <T> Optional<Attribute<T>> found(T value, ValueState state) {
            return Optional.of(new Attribute<>(Optional.of(value), state));
        }

        @Override
        public String toString() {
            return "Paper[" + number + "]";
        }
    }
}
