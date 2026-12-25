package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class EncodingTest {

    private static final int MAX_FIELD = 65_535;

    /** The full example at the end of part 01, section 21.2. */
    @Test
    void theFullExampleOfTheSpecificationHas54Bytes() {
        byte[] info = Encoding.of(Label.UNLOCK_KEY).id(Vectors.VAULT).text("VAULT_CODE").toBytes();

        assertEquals(54, info.length);
        assertEquals(
                "0016646f637661756c742f76312f756e6c6f636b2d6b6579"
                        + "001000000000000040008000000000000001"
                        + "000a5641554c545f434f4445",
                Vectors.HEX.formatHex(info));
    }

    static Stream<Arguments> entries() {
        return Vectors.encodings().stream()
                .map(entry -> Arguments.of(entry.get("id").getAsString(), entry));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("entries")
    void writesEachTestVector(String id, JsonObject entry) {
        assertArrayEquals(Vectors.encoding(id), Vectors.encode(entry));
    }

    @Test
    void aFieldHasMax65535Bytes() {
        byte[] encoded = fields().bytes(new byte[MAX_FIELD]).toBytes();
        int start = fields().toBytes().length;

        assertEquals(start + 2 + MAX_FIELD, encoded.length);
        assertEquals((byte) 0xff, encoded[start]);
        assertEquals((byte) 0xff, encoded[start + 1]);
        assertRefused(() -> fields().bytes(new byte[MAX_FIELD + 1]));
        assertRefused(() -> fields().text("a".repeat(MAX_FIELD + 1)));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, Integer.MIN_VALUE})
    void aNegativeIntIsRefused(int value) {
        assertRefused(() -> fields().integer(value));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 256})
    void aU8IsOneByte(int value) {
        assertRefused(() -> fields().u8(value));
    }

    @Test
    void theLargestNumbersAreWritten() {
        assertField("0001ff", fields().u8(255));
        assertField("00047fffffff", fields().integer(Integer.MAX_VALUE));
    }

    @Test
    void aTimeIsSignedMilliseconds() {
        assertField("000800000000000003e8", fields().time(Instant.ofEpochSecond(1)));
        assertField("0008ffffffffffffffff", fields().time(Instant.ofEpochMilli(-1)));
    }

    @Test
    void anEmptyFieldIsWrittenAsItsLength() {
        assertField("0000", fields().text(""));
        assertField("0000", fields().bytes(new byte[0]));
    }

    /**
     * With a question mark for the wrong character, this text and "?" would give the same bytes.
     */
    @Test
    void aTextIsUtf8AndAWrongOneIsRefused() {
        assertField("0002c3a4", fields().text("\u00e4"));
        assertRefused(() -> fields().text("\ud83d"));
    }

    /**
     * The second map joins the fields without their lengths. It must meet two lists with the same
     * bytes, else the samples could not show a fault.
     */
    @Test
    void differentFieldsNeverGiveTheSameBytes() {
        Random random = new Random(1);
        Map<String, List<String>> encoded = new HashMap<>();
        Map<String, List<String>> joined = new HashMap<>();
        Set<List<String>> lists = new HashSet<>();
        int faultsWithoutLengths = 0;
        for (int round = 0; round < 20_000; round++) {
            List<String> fields = randomFields(random);
            lists.add(fields);
            Encoding encoding = fields();
            fields.forEach(field -> encoding.bytes(Vectors.HEX.parseHex(field)));

            List<String> before =
                    encoded.putIfAbsent(Vectors.HEX.formatHex(encoding.toBytes()), fields);

            assertTrue(before == null || before.equals(fields), () -> before + " and " + fields);
            List<String> sameJoined = joined.putIfAbsent(String.join("", fields), fields);
            if (sameJoined != null && !sameJoined.equals(fields)) {
                faultsWithoutLengths++;
            }
        }
        assertEquals(lists.size(), encoded.size());
        assertTrue(faultsWithoutLengths > 0);
    }

    /** Few short fields of few different bytes, so that equal joined bytes are frequent. */
    private static List<String> randomFields(Random random) {
        List<String> fields = new ArrayList<>();
        int count = random.nextInt(4);
        for (int field = 0; field < count; field++) {
            StringBuilder hex = new StringBuilder();
            int size = random.nextInt(4);
            for (int at = 0; at < size; at++) {
                hex.append("0").append(random.nextInt(3));
            }
            fields.add(hex.toString());
        }
        return fields;
    }

    private static Encoding fields() {
        return Encoding.of(Label.SESSION_LOCK);
    }

    private static void assertField(String expected, Encoding encoding) {
        String start = Vectors.HEX.formatHex(fields().toBytes());
        assertEquals(start + expected, Vectors.HEX.formatHex(encoding.toBytes()));
    }

    private static void assertRefused(Runnable use) {
        assertThrows(IllegalArgumentException.class, use::run);
    }
}
