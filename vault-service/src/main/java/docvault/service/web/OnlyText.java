package docvault.service.web;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import java.io.IOException;
import java.time.DateTimeException;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Reads a value that has one spelling as a JSON text. The readers of the library also take a
 * number, a list or another spelling.
 */
final class OnlyText<T> extends JsonDeserializer<T> {

    private final Class<T> type;
    private final Pattern form;
    private final Function<String, T> parser;

    OnlyText(Class<T> type, Pattern form, Function<String, T> parser) {
        this.type = type;
        this.form = form;
        this.parser = parser;
    }

    @Override
    public T deserialize(JsonParser json, DeserializationContext context) throws IOException {
        if (!json.hasToken(JsonToken.VALUE_STRING)) {
            return context.reportInputMismatch(type, "Not a text");
        }
        String text = json.getText();
        if (form.matcher(text).matches()) {
            try {
                return parser.apply(text);
            } catch (DateTimeException e) {
                // A form like 1970-02-30. The answer is the same as for another form.
            }
        }
        throw context.weirdStringException(text, type, "Wrong form");
    }
}
