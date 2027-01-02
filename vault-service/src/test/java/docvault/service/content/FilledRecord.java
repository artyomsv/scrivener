package docvault.service.content;

import docvault.pack.api.ValueState;
import docvault.service.document.Place;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A record with a value in each of its fields, also in one that somebody adds later. So a test can
 * look for each value, and nobody has to write the new field into the test.
 *
 * @param values the text of each value by its place, for example {@code vault.persons.name}
 */
public record FilledRecord<T>(T content, Map<String, String> values) {

    /** No other number of an export is like these. */
    private static final int FIRST_NUMBER = 770_001;

    /** Goes on over all records, so no two of them have the same number. */
    private static final AtomicInteger NEXT = new AtomicInteger(FIRST_NUMBER);

    /** Fills one record. Each value is another one, but not each constant of an enum. */
    private static final class Filler {

        private final Map<String, Object> given;
        private final Map<String, String> values = new LinkedHashMap<>();

        private Filler(Map<String, Object> given) {
            this.given = given;
        }

        private Object make(Type type, Map<TypeVariable<?>, Type> known, String place) {
            if (given.containsKey(place)) {
                return given.get(place);
            }
            return switch (type) {
                case TypeVariable<?> open -> make(known.get(open), known, place);
                case ParameterizedType generic -> generic(generic, known, place);
                case Class<?> simple when simple.isRecord() && simple != Place.class ->
                        record(simple, Map.of(), place);
                case Class<?> simple -> value(simple, place);
                default -> throw new IllegalArgumentException("no value for " + type);
            };
        }

        private Object generic(
                ParameterizedType type, Map<TypeVariable<?>, Type> known, String place) {
            Class<?> raw = (Class<?>) type.getRawType();
            Type[] arguments = type.getActualTypeArguments();
            if (raw == Optional.class) {
                return Optional.of(make(arguments[0], known, place));
            }
            if (raw == List.class) {
                return List.of(make(arguments[0], known, place));
            }
            Map<TypeVariable<?>, Type> inside = new HashMap<>();
            for (int index = 0; index < arguments.length; index++) {
                Type argument = arguments[index];
                inside.put(
                        raw.getTypeParameters()[index],
                        argument instanceof TypeVariable<?> open ? known.get(open) : argument);
            }
            return record(raw, inside, place);
        }

        private Object record(Class<?> type, Map<TypeVariable<?>, Type> known, String place) {
            RecordComponent[] fields = type.getRecordComponents();
            Object[] contents =
                    Arrays.stream(fields)
                            .map(field ->
                                    make(
                                            field.getGenericType(),
                                            known,
                                            place + "." + field.getName()))
                            .toArray();
            Class<?>[] types =
                    Arrays.stream(fields).map(RecordComponent::getType).toArray(Class<?>[]::new);
            try {
                return type.getDeclaredConstructor(types).newInstance(contents);
            } catch (NoSuchMethodException
                    | InstantiationException
                    | IllegalAccessException
                    | InvocationTargetException e) {
                throw new IllegalStateException(place, e);
            }
        }

        private Object value(Class<?> type, String place) {
            int number = NEXT.getAndIncrement();
            Object value = type.isEnum() ? constant(type) : simple(type, number, place);
            values.put(
                    place,
                    value instanceof Place page ? Integer.toString(page.page()) : value.toString());
            return value;
        }

        /**
         * A property is never CALCULATED, and only the word for CHECKED is the same in the files.
         */
        private static Object constant(Class<?> type) {
            return type == ValueState.class ? ValueState.CHECKED : type.getEnumConstants()[0];
        }

        private static Object simple(Class<?> type, int number, String place) {
            return switch (type.getSimpleName()) {
                case "String" -> "TEST-" + place;
                case "int", "Integer" -> number;
                case "long" -> (long) number;
                case "boolean" -> true;
                case "UUID" -> UUID.randomUUID();
                case "BigDecimal" -> BigDecimal.valueOf(number);
                case "Instant" -> Instant.ofEpochSecond(number);
                case "LocalDate" -> LocalDate.ofEpochDay(number - FIRST_NUMBER);
                case "Place" ->
                        new Place(
                                number,
                                List.of(
                                        BigDecimal.ZERO,
                                        BigDecimal.ZERO,
                                        BigDecimal.ONE,
                                        BigDecimal.ONE));
                default -> throw new IllegalArgumentException(place + " has a new kind of value");
            };
        }
    }

    /**
     * @param name the first word of each place
     * @param given what the test needs at a place. It is not one of the values
     */
    public static <T> FilledRecord<T> of(Class<T> type, String name, Map<String, Object> given) {
        Filler filler = new Filler(given);
        T content = type.cast(filler.record(type, Map.of(), name));
        return new FilledRecord<>(content, filler.values);
    }
}
