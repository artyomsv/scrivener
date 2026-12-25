package docvault.crypto;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Reads the file with the test values of part 01, section 21. Tests in other languages use it too.
 */
final class Vectors {

    static final HexFormat HEX = HexFormat.of();

    static final UUID VAULT = UUID.fromString("00000000-0000-4000-8000-000000000001");
    static final UUID METHOD = UUID.fromString("00000000-0000-4000-8000-000000000002");
    static final UUID RECORD = UUID.fromString("00000000-0000-4000-8000-000000000003");
    static final UUID JOB = UUID.fromString("00000000-0000-4000-8000-000000000004");

    private static final JsonObject FILE = read();

    private Vectors() {}

    private static JsonObject read() {
        try {
            String text = Files.readString(Path.of("src/test/vectors/suite-1.json"));
            return JsonParser.parseString(text).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static List<JsonObject> encodings() {
        return objects("encodings");
    }

    static byte[] encoding(String id) {
        return hex(withId("encodings", id), "bytes");
    }

    /** The label and the fields of an entry, written by the code of the product. */
    static byte[] encode(JsonObject entry) {
        Encoding encoding = Encoding.of(label(entry.get("label").getAsString()));
        for (JsonElement field : entry.getAsJsonArray("fields")) {
            add(encoding, field.getAsJsonObject());
        }
        return encoding.toBytes();
    }

    static byte[] value(String id, String name) {
        return hex(withId("values", id), name);
    }

    private static Label label(String text) {
        return Arrays.stream(Label.values())
                .filter(label -> label.text().equals(text))
                .findFirst()
                .orElseThrow();
    }

    private static void add(Encoding encoding, JsonObject field) {
        JsonElement value = field.get("value");
        String type = field.get("type").getAsString();
        switch (type) {
            case "ID" -> encoding.id(UUID.fromString(value.getAsString()));
            case "TEXT" -> encoding.text(value.getAsString());
            case "U8" -> encoding.u8(value.getAsInt());
            case "INT" -> encoding.integer(value.getAsInt());
            case "TIME" -> encoding.time(Instant.parse(value.getAsString()));
            case "BYTES" -> encoding.bytes(HEX.parseHex(value.getAsString()));
            default -> throw new IllegalStateException("The type " + type + " is not known");
        }
    }

    private static JsonObject withId(String list, String id) {
        return objects(list).stream()
                .filter(entry -> entry.get("id").getAsString().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private static List<JsonObject> objects(String list) {
        return FILE.getAsJsonArray(list).asList().stream()
                .map(JsonElement::getAsJsonObject)
                .toList();
    }

    private static byte[] hex(JsonObject entry, String name) {
        return HEX.parseHex(entry.get(name).getAsString());
    }
}
