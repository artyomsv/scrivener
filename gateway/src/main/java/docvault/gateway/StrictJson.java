package docvault.gateway;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.core.json.JsonWriteFeature;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Walks through a JSON text once and refuses all that the caller does not expect. A double key and
 * a depth over 32 give an exception of Jackson. Each method starts at the first token of a value
 * and stops at its last one.
 */
final class StrictJson implements AutoCloseable {

    /** Reads the value of the field with this name, or refuses the name. */
    @FunctionalInterface
    interface FieldReader {
        Object read(String name) throws IOException, AiRefusedException;
    }

    @FunctionalInterface
    interface ItemReader {
        void read() throws IOException, AiRefusedException;
    }

    private static final int MAX_DEPTH = 32;

    private static final JsonFactory JSON =
            JsonFactory.builder()
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    // Else a sign of 4 bytes goes out as an escape with 12.
                    .enable(JsonWriteFeature.COMBINE_UNICODE_SURROGATES_IN_UTF8)
                    .streamReadConstraints(
                            StreamReadConstraints.builder().maxNestingDepth(MAX_DEPTH).build())
                    .build();

    private final JsonParser json;

    StrictJson(byte[] text) throws IOException {
        json = JSON.createParser(text);
    }

    /** The stream stays open. The one who opened it reads what is left. */
    StrictJson(InputStream text) throws IOException {
        json = JSON.createParser(text);
        json.disable(JsonParser.Feature.AUTO_CLOSE_SOURCE);
    }

    /** For the new texts of the gateway. */
    static JsonGenerator writer(OutputStream target) throws IOException {
        return JSON.createGenerator(target);
    }

    /** The name of a constant on the wire. {@link #oneOf} reads it. */
    static String nameOf(Enum<?> constant) {
        return constant.name().toLowerCase(Locale.ROOT);
    }

    @Override
    public void close() throws IOException {
        json.close();
    }

    /** The whole text is this one object. */
    JsonFields document(FieldReader reader) throws IOException, AiRefusedException {
        json.nextToken();
        JsonFields fields = object(reader);
        require(json.nextToken() == null);
        return fields;
    }

    JsonFields object(FieldReader reader) throws IOException, AiRefusedException {
        require(json.currentToken() == JsonToken.START_OBJECT);
        Map<String, Object> values = new HashMap<>();
        while (json.nextToken() == JsonToken.FIELD_NAME) {
            String name = json.currentName();
            json.nextToken();
            values.put(name, reader.read(name));
        }
        return new JsonFields(values);
    }

    boolean isList() {
        return json.currentToken() == JsonToken.START_ARRAY;
    }

    /** Returns the number of items. No permitted field is an empty list. */
    int list(ItemReader reader) throws IOException, AiRefusedException {
        int count = anyList(reader);
        require(count > 0);
        return count;
    }

    /** Also an empty one. */
    int anyList(ItemReader reader) throws IOException, AiRefusedException {
        require(isList());
        int count = 0;
        while (json.nextToken() != JsonToken.END_ARRAY) {
            reader.read();
            count++;
        }
        return count;
    }

    boolean isObject() {
        return json.currentToken() == JsonToken.START_OBJECT;
    }

    boolean isNull() {
        return json.currentToken() == JsonToken.VALUE_NULL;
    }

    boolean isWholeNumber() {
        return json.currentToken() == JsonToken.VALUE_NUMBER_INT;
    }

    boolean isText() {
        return json.currentToken() == JsonToken.VALUE_STRING;
    }

    String text() throws IOException, AiRefusedException {
        require(isText());
        return whole(json.getText());
    }

    /** Half of a sign (a lone surrogate) is no text: no receiver can read it. */
    private static String whole(String text) throws AiRefusedException {
        require(text.codePoints().noneMatch(sign -> sign >= 0xD800 && sign <= 0xDFFF));
        return text;
    }

    /** The name of a constant, in small letters. */
    <E extends Enum<E>> E oneOf(Class<E> type) throws IOException, AiRefusedException {
        String text = text();
        for (E constant : type.getEnumConstants()) {
            if (nameOf(constant).equals(text)) {
                return constant;
            }
        }
        throw AiRefusedException.field();
    }

    boolean truth() throws AiRefusedException {
        require(json.currentToken().isBoolean());
        return json.currentToken() == JsonToken.VALUE_TRUE;
    }

    BigInteger wholeNumber() throws IOException, AiRefusedException {
        require(isWholeNumber());
        return json.getBigIntegerValue();
    }

    double number() throws IOException, AiRefusedException {
        require(json.currentToken().isNumeric());
        return json.getDoubleValue();
    }

    /** Any object. Nothing of it is kept. */
    boolean skippedObject() throws IOException, AiRefusedException {
        require(isObject());
        return skip();
    }

    /** Any value. Nothing of it is kept. */
    boolean skip() throws IOException {
        json.skipChildren();
        return true;
    }

    /** The object as a new text. Each "$ref" in it points into the same schema. */
    String schema(int maxBytes) throws IOException, AiRefusedException {
        require(json.currentToken() == JsonToken.START_OBJECT);
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        try (JsonGenerator out = JSON.createGenerator(text)) {
            out.copyCurrentEventExact(json);
            for (int open = 1; open > 0; ) {
                JsonToken token = json.nextToken();
                if (token == JsonToken.FIELD_NAME || token == JsonToken.VALUE_STRING) {
                    whole(json.getText());
                }
                out.copyCurrentEventExact(json);
                if (token == JsonToken.FIELD_NAME && json.currentName().equals("$ref")) {
                    json.nextToken();
                    require(text().startsWith("#"));
                    out.copyCurrentEventExact(json);
                } else if (token.isStructStart()) {
                    open++;
                } else if (token.isStructEnd()) {
                    open--;
                }
            }
        }
        require(text.size() <= maxBytes);
        return text.toString(StandardCharsets.UTF_8);
    }

    static void require(boolean rule) throws AiRefusedException {
        if (!rule) {
            throw AiRefusedException.field();
        }
    }
}
