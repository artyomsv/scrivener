package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import docvault.arch.Covers;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** A PATCH must tell "no change" from "remove the value" (docs/spec/03, section 1). */
@Covers("NFR-68")
class SentTest {

    private static final ObjectMapper JSON = mapper();

    private record Item(String label) {}

    private record Body(Sent<String> name, Sent<List<Item>> items) {}

    private static ObjectMapper mapper() {
        ObjectMapper mapper = new ObjectMapper();
        new StrictJson().customize(mapper);
        return mapper;
    }

    @Test
    void aFieldThatIsNotThereIsNotAFieldWithNull() throws Exception {
        Body name = read("{\"name\": null}");
        assertEquals(Sent.nothing(), name.name());
        assertNull(name.items());

        Body items = read("{\"items\": null}");
        assertNull(items.name());
        assertEquals(Sent.nothing(), items.items());
    }

    @Test
    void aValueHasItsUsualReader() throws Exception {
        assertEquals(
                new Body(Sent.of("TEST-name"), Sent.of(List.of(new Item("TEST-item")))),
                read("{\"name\": \"TEST-name\", \"items\": [{\"label\": \"TEST-item\"}]}"));
        assertEquals(Sent.of(""), read("{\"name\": \"\"}").name());
        assertEquals(Sent.of(List.of()), read("{\"items\": []}").items());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"name\": 1}",
                "{\"name\": {}}",
                "{\"items\": \"TEST\"}",
                "{\"items\": [{\"other\": \"TEST\"}]}"
            })
    void aWrongTypeAndAnUnknownFieldStayAFault(String body) {
        assertThrows(MismatchedInputException.class, () -> read(body));
    }

    private static Body read(String body) throws JsonProcessingException {
        return JSON.readValue(body, Body.class);
    }
}
