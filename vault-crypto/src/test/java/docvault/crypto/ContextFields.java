package docvault.crypto;

import java.lang.reflect.Constructor;
import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/** Makes context records with test values. It reads their fields from the code. */
final class ContextFields {

    private ContextFields() {}

    /** A record of this type. It has the same values each time. */
    static Record sample(Class<?> type) {
        return create(type, values(type));
    }

    /**
     * The names of the fields that can have another value, and the record is still accepted. The
     * sample itself must be accepted, because else each field looks bound.
     */
    static List<String> unbound(Class<?> type, Predicate<Record> accepts) {
        if (!accepts.test(sample(type))) {
            throw new AssertionError(type + " is not accepted with the same values");
        }
        RecordComponent[] fields = type.getRecordComponents();
        List<String> unbound = new ArrayList<>();
        for (int at = 0; at < fields.length; at++) {
            Object[] values = values(type);
            values[at] = changed(values[at]);
            if (accepts.test(create(type, values))) {
                unbound.add(fields[at].getName());
            }
        }
        return unbound;
    }

    private static Object[] values(Class<?> type) {
        RecordComponent[] fields = type.getRecordComponents();
        Object[] values = new Object[fields.length];
        for (int at = 0; at < fields.length; at++) {
            values[at] = value(fields[at].getType(), at + 1);
        }
        return values;
    }

    /** Two fields of one type get different values. */
    private static Object value(Class<?> type, int number) {
        if (type == UUID.class) {
            return new UUID(number, number);
        }
        if (type == String.class) {
            return "TEST-" + number;
        }
        if (type == int.class) {
            return number;
        }
        if (type == Instant.class) {
            return Instant.ofEpochMilli(number);
        }
        if (type.isEnum()) {
            return type.getEnumConstants()[0];
        }
        throw new IllegalStateException("No test value for a field of the type " + type);
    }

    private static Object changed(Object value) {
        return switch (value) {
            case UUID id -> new UUID(id.getMostSignificantBits(), id.getLeastSignificantBits() + 1);
            case String text -> text.replace("TEST", "TESU");
            case Integer number -> number + 1;
            case Instant time -> time.plusMillis(1);
            case Enum<?> constant -> constant.getDeclaringClass().getEnumConstants()[1];
            default -> throw new IllegalStateException("No other value for " + value);
        };
    }

    private static Record create(Class<?> type, Object[] values) {
        Class<?>[] types =
                Arrays.stream(type.getRecordComponents())
                        .map(RecordComponent::getType)
                        .toArray(Class<?>[]::new);
        try {
            Constructor<?> constructor = type.getDeclaredConstructor(types);
            constructor.setAccessible(true);
            return (Record) constructor.newInstance(values);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot make a " + type, e);
        }
    }
}
