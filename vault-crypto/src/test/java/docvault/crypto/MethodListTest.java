package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.crypto.MethodList.Kind;
import docvault.crypto.MethodList.Method;
import docvault.crypto.MethodList.State;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The check value of the method list (part 01, section 6.2). */
class MethodListTest {

    /** Behind {@link Vectors#METHOD} as unsigned bytes, but before it as signed numbers. */
    private static final UUID LAST = UUID.fromString("f0000000-0000-4000-8000-000000000002");

    private static final byte[] PUBLIC_KEY = Vectors.value("V3c", "output");

    private static final byte[] OTHER_KEY = Samples.counting(0xa0, 32);

    private static final Method CODE =
            new Method(Vectors.METHOD, Kind.VAULT_CODE, State.ACTIVE, PUBLIC_KEY, 1);

    private static final Method RECOVERY =
            new Method(LAST, Kind.RECOVERY_KEY, State.ENROLLED, OTHER_KEY, 1);

    /** The same script with node:crypto that gives V7 calculated this value for both methods. */
    private static final String VALUE_OF_TWO =
            "f2a60eaf8e1f92fcb8c249a64af9a94d2a7748b18c2d810729387dc87c68f2f2";

    private final Suite1 suite = new Suite1();

    @Test
    void theMessageHasTheEncodingOfTheSpecification() {
        assertArrayEquals(Vectors.encoding("V7-message"), list(CODE).message());
    }

    @Test
    void theValueOfTheSpecification() {
        assertArrayEquals(Vectors.value("V7", "output"), check(list(CODE)));
    }

    @Test
    void theOrderOfTheInputDoesNotChangeTheValue() {
        assertEquals(VALUE_OF_TWO, Vectors.HEX.formatHex(check(list(CODE, RECOVERY))));
        assertEquals(VALUE_OF_TWO, Vectors.HEX.formatHex(check(list(RECOVERY, CODE))));
    }

    /** Each list differs in one thing from the list of both methods. */
    static List<MethodList> changedLists() {
        UUID otherId = UUID.fromString("f0000000-0000-4000-8000-000000000003");
        Method third = new Method(otherId, Kind.VAULT_CODE, State.ENROLLED, PUBLIC_KEY, 1);
        return List.of(
                new MethodList(Vectors.RECORD, 1, List.of(CODE, RECOVERY)),
                new MethodList(Vectors.VAULT, 2, List.of(CODE, RECOVERY)),
                list(CODE, new Method(otherId, Kind.RECOVERY_KEY, State.ENROLLED, OTHER_KEY, 1)),
                list(CODE, new Method(LAST, Kind.VAULT_CODE, State.ENROLLED, OTHER_KEY, 1)),
                list(CODE, new Method(LAST, Kind.RECOVERY_KEY, State.ACTIVE, OTHER_KEY, 1)),
                list(CODE, new Method(LAST, Kind.RECOVERY_KEY, State.ENROLLED, PUBLIC_KEY, 1)),
                list(CODE, new Method(LAST, Kind.RECOVERY_KEY, State.ENROLLED, OTHER_KEY, 2)),
                list(CODE),
                list(RECOVERY),
                list(),
                list(CODE, RECOVERY, third));
    }

    @ParameterizedTest
    @MethodSource("changedLists")
    void anyChangeGivesAnotherValue(MethodList changed) {
        assertFalse(isCheck(changed, Vectors.HEX.parseHex(VALUE_OF_TWO)));
    }

    @Test
    void allChangesGiveDifferentValues() {
        List<String> values =
                changedLists().stream()
                        .map(changed -> Vectors.HEX.formatHex(check(changed)))
                        .toList();

        assertEquals(values.size(), values.stream().distinct().count());
    }

    @Test
    void onlyTheRightValueAndTheRightKeyMatch() {
        byte[] right = Vectors.value("V7", "output");
        assertTrue(isCheck(list(CODE), right));

        byte[] changed = right.clone();
        changed[31]++;
        assertFalse(isCheck(list(CODE), changed));
        assertFalse(isCheck(list(CODE), Arrays.copyOf(right, 31)));
        assertFalse(isCheck(list(CODE), new byte[0]));
        try (KeyBytes other = KeyBytes.random()) {
            assertFalse(suite.isMethodListCheck(other, list(CODE), right));
        }
    }

    @Test
    void anUntestedMethodIsRefused() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new Method(LAST, Kind.RECOVERY_KEY, State.UNTESTED, OTHER_KEY, 1));
    }

    @Test
    void aMethodThatIsThereTwiceIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> list(CODE, RECOVERY, CODE));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 31, 33})
    void aPublicKeyOfAnotherSizeIsRefused(int size) {
        assertThrows(
                IllegalArgumentException.class,
                () -> new Method(LAST, Kind.VAULT_CODE, State.ACTIVE, new byte[size], 1));
    }

    @Test
    void aLaterChangeOfTheArrayDoesNotChangeTheList() {
        byte[] outside = PUBLIC_KEY.clone();
        Method method = new Method(Vectors.METHOD, Kind.VAULT_CODE, State.ACTIVE, outside, 1);
        Arrays.fill(outside, (byte) 0);

        assertArrayEquals(Vectors.value("V7", "output"), check(list(method)));
    }

    private static MethodList list(Method... methods) {
        return new MethodList(Vectors.VAULT, 1, List.of(methods));
    }

    private byte[] check(MethodList list) {
        try (KeyBytes vaultKey = KeyBytes.copyOf(Vectors.value("V7", "input"))) {
            return suite.methodListCheck(vaultKey, list);
        }
    }

    private boolean isCheck(MethodList list, byte[] check) {
        try (KeyBytes vaultKey = KeyBytes.copyOf(Vectors.value("V7", "input"))) {
            return suite.isMethodListCheck(vaultKey, list, check);
        }
    }
}
