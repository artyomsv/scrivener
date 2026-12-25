package docvault.gateway;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import docvault.job.contract.ToolSet;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.util.EnumMap;
import java.util.Map;

/**
 * Our own definitions of the five tools (docs/spec/06, section 8). The provider gets these and
 * never the ones of the sandbox, so a hacked sandbox cannot change them.
 */
final class AiToolDefinitions {

    private static final String FILE = "/contract/v1/tools.json";

    private final Map<AiTool, String> texts;

    private AiToolDefinitions(Map<AiTool, String> texts) {
        this.texts = texts;
    }

    /** The file is a list in the order of {@link AiTool}. All else is a fault of the build. */
    static AiToolDefinitions load() {
        Map<AiTool, String> texts = new EnumMap<>(AiTool.class);
        JsonFactory format = new JsonFactory();
        try (InputStream file = ToolSet.class.getResourceAsStream(FILE);
                JsonParser json = format.createParser(file)) {
            check(json.nextToken() == JsonToken.START_ARRAY);
            for (AiTool tool : AiTool.values()) {
                check(json.nextToken() == JsonToken.START_OBJECT);
                String text = copy(format, json);
                check(text.startsWith("{\"name\":\"" + StrictJson.nameOf(tool) + "\","));
                texts.put(tool, text);
            }
            check(json.nextToken() == JsonToken.END_ARRAY);
        } catch (IOException e) {
            throw new IllegalStateException("No tool definitions", e);
        }
        return new AiToolDefinitions(texts);
    }

    private static String copy(JsonFactory format, JsonParser json) throws IOException {
        StringWriter text = new StringWriter();
        try (JsonGenerator out = format.createGenerator(text)) {
            out.copyCurrentStructure(json);
        }
        return text.toString();
    }

    private static void check(boolean rule) {
        if (!rule) {
            throw new IllegalStateException("Wrong tool definitions");
        }
    }

    /** One JSON object with name, description and parameters. */
    String of(AiTool tool) {
        return texts.get(tool);
    }
}
