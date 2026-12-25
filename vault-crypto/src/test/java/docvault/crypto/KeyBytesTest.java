package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.Serializable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The key part of T-CRY-08: a key array is zero after close(). */
class KeyBytesTest {

    @Test
    void eachRandomKeyIsNew() {
        try (KeyBytes first = KeyBytes.random();
                KeyBytes second = KeyBytes.random()) {
            assertEquals(32, first.copy().length);
            assertFalse(first.isSameAs(second));
        }
    }

    @Test
    void aChangeOfAnArrayOutsideDoesNotChangeTheKey() {
        byte[] outside = Samples.counting(0x40, 32);
        try (KeyBytes key = KeyBytes.copyOf(outside)) {
            Arrays.fill(outside, (byte) 0);
            Arrays.fill(key.copy(), (byte) 0);

            assertArrayEquals(Samples.counting(0x40, 32), key.copy());
        }
    }

    @Test
    void comparesTheBytes() {
        byte[] other = Samples.counting(0x40, 32);
        other[31]++;
        try (KeyBytes key = KeyBytes.copyOf(Samples.counting(0x40, 32));
                KeyBytes same = KeyBytes.copyOf(Samples.counting(0x40, 32));
                KeyBytes changed = KeyBytes.copyOf(other)) {
            assertTrue(key.isSameAs(same));
            assertFalse(key.isSameAs(changed));
        }
    }

    @Test
    void closeOverwritesTheArray() throws ReflectiveOperationException {
        KeyBytes key = KeyBytes.copyOf(Samples.counting(0x40, 32));
        Field field = KeyBytes.class.getDeclaredField("bytes");
        field.setAccessible(true);
        byte[] inside = (byte[]) field.get(key);
        assertArrayEquals(Samples.counting(0x40, 32), inside);

        key.close();

        assertArrayEquals(new byte[32], inside);
    }

    @Test
    void aClosedKeyIsRefused() {
        KeyBytes closed = KeyBytes.random();
        closed.close();
        closed.close();

        assertThrows(IllegalStateException.class, closed::copy);
        try (KeyBytes open = KeyBytes.random()) {
            assertThrows(IllegalStateException.class, () -> closed.isSameAs(open));
            assertThrows(IllegalStateException.class, () -> open.isSameAs(closed));
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 16, 31, 33})
    void anotherSizeIsRefusedWithoutAKeyByteInTheText(int size) {
        byte[] wrong = new byte[size];
        Arrays.fill(wrong, (byte) 0x77);

        IllegalArgumentException refusal =
                assertThrows(IllegalArgumentException.class, () -> KeyBytes.copyOf(wrong));

        assertEquals("A key has 32 bytes and not " + size, refusal.getMessage());
    }

    @Test
    void noTextShowsAKeyByte() {
        KeyBytes key = KeyBytes.copyOf(Samples.counting(0x40, 32));
        assertEquals("KeyBytes[32]", key.toString());

        key.close();

        assertEquals("KeyBytes[32]", key.toString());
        IllegalStateException refusal = assertThrows(IllegalStateException.class, key::copy);
        assertEquals("The key is closed", refusal.getMessage());
    }

    @Test
    void hasNoEqualsAndNoSerialisation() {
        List<String> methods =
                Arrays.stream(KeyBytes.class.getDeclaredMethods()).map(Method::getName).toList();

        assertTrue(methods.contains("toString"), methods.toString());
        assertFalse(methods.contains("equals"), methods.toString());
        assertFalse(methods.contains("hashCode"), methods.toString());
        assertFalse(Serializable.class.isAssignableFrom(KeyBytes.class));
    }
}
