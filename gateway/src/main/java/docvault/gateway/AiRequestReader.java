package docvault.gateway;

import static docvault.gateway.StrictJson.require;

import docvault.gateway.AiRequest.AnswerFormat;
import docvault.gateway.AiRequest.FormatType;
import docvault.gateway.AiRequest.OutputField;
import docvault.gateway.AiRequest.Schema;
import docvault.gateway.AiRequest.ToolChoice;
import docvault.gateway.AiRequest.ToolRule;
import docvault.job.contract.ToolSet;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Reads an AI request with the field table of docs/spec/04, section 19.3. What is not in this table
 * is refused, so a field that a provider adds later never gets through.
 */
final class AiRequestReader {

    static final int MAX_MESSAGES = 200;
    static final int MAX_SCHEMA_BYTES = 64 * 1024;

    private static final String SCHEMA_NAME = "[A-Za-z0-9_-]{1,64}";

    /** The other types run at the provider, or their input is no JSON. */
    enum ToolType {
        FUNCTION
    }

    private final AiJob job;
    private final StrictJson json;
    private final AiMessageReader messageReader;
    private final List<AiMessage> messages = new ArrayList<>();
    private final Set<AiTool> tools = EnumSet.noneOf(AiTool.class);

    private AiRequestReader(AiJob job, StrictJson json) {
        this.job = job;
        this.json = json;
        this.messageReader = new AiMessageReader(json);
    }

    static AiRequest read(InputStream body, AiJob job) throws AiRefusedException {
        try (StrictJson json = new StrictJson(body)) {
            return new AiRequestReader(job, json).request();
        } catch (IOException e) {
            // No JSON, a double key or too deep. The message can hold a part of the request.
            // A broken connection comes here too. The route finds it when it reads the rest.
            throw AiRefusedException.field();
        }
    }

    private AiRequest request() throws IOException, AiRefusedException {
        JsonFields fields = json.document(this::requestField);
        if (!fields.has("model")) {
            throw AiRefusedException.model();
        }
        require(!messages.isEmpty());
        require(fields.has("max_tokens") != fields.has("max_completion_tokens"));
        boolean old = fields.has("max_tokens");
        return new AiRequest(
                List.copyOf(messages),
                old ? OutputField.MAX_TOKENS : OutputField.MAX_COMPLETION_TOKENS,
                fields.required(old ? "max_tokens" : "max_completion_tokens", Integer.class),
                fields.optional("temperature", Double.class),
                fields.optional("response_format", AnswerFormat.class),
                Set.copyOf(tools),
                fields.optional("tool_choice", ToolChoice.class),
                fields.has("parallel_tool_calls"));
    }

    private Object requestField(String name) throws IOException, AiRefusedException {
        return switch (name) {
            case "model" -> model();
            case "messages" -> json.list(this::addMessage);
            case "max_tokens", "max_completion_tokens" -> outputTokens();
            case "temperature" -> temperature();
            case "response_format" -> answerFormat();
            case "tools" -> json.list(this::addTool);
            case "tool_choice" -> toolChoice();
            case "parallel_tool_calls", "stream" -> onlyFalse();
            case "n" -> onlyOne();
            default -> throw AiRefusedException.field();
        };
    }

    private String model() throws IOException, AiRefusedException {
        if (!json.text().equals(job.model())) {
            throw AiRefusedException.model();
        }
        return job.model();
    }

    private void addMessage() throws IOException, AiRefusedException {
        require(messages.size() < MAX_MESSAGES);
        messages.add(messageReader.message());
    }

    private int outputTokens() throws IOException, AiRefusedException {
        BigInteger tokens = json.wholeNumber();
        require(tokens.signum() > 0);
        if (tokens.compareTo(BigInteger.valueOf(job.maxOutputTokensPerCall())) > 0) {
            throw AiRefusedException.model();
        }
        return tokens.intValueExact();
    }

    private double temperature() throws IOException, AiRefusedException {
        double temperature = json.number();
        require(temperature >= 0 && temperature <= 1);
        return temperature;
    }

    private boolean onlyFalse() throws AiRefusedException {
        require(!json.truth());
        return false;
    }

    private BigInteger onlyOne() throws IOException, AiRefusedException {
        BigInteger number = json.wholeNumber();
        require(number.equals(BigInteger.ONE));
        return number;
    }

    private AnswerFormat answerFormat() throws IOException, AiRefusedException {
        JsonFields fields = json.object(this::formatField);
        FormatType type = fields.required("type", FormatType.class);
        Optional<Schema> schema = fields.optional("json_schema", Schema.class);
        require(schema.isPresent() == (type == FormatType.JSON_SCHEMA));
        return new AnswerFormat(type, schema);
    }

    private Object formatField(String name) throws IOException, AiRefusedException {
        return switch (name) {
            case "type" -> json.oneOf(FormatType.class);
            case "json_schema" -> schema();
            default -> throw AiRefusedException.field();
        };
    }

    private Schema schema() throws IOException, AiRefusedException {
        JsonFields fields = json.object(this::schemaField);
        String name = fields.required("name", String.class);
        require(name.matches(SCHEMA_NAME));
        return new Schema(
                name,
                fields.optional("strict", Boolean.class).orElse(false),
                fields.required("schema", String.class));
    }

    private Object schemaField(String name) throws IOException, AiRefusedException {
        return switch (name) {
            case "name" -> json.text();
            case "strict" -> json.truth();
            case "schema" -> json.schema(MAX_SCHEMA_BYTES);
            default -> throw AiRefusedException.field();
        };
    }

    /** The definition of the sandbox is thrown away. Only the name of the tool stays. */
    private void addTool() throws IOException, AiRefusedException {
        require(job.tools() == ToolSet.AGENT);
        require(tools.add(namedTool(this::definitionField)));
    }

    private Object definitionField(String name) throws IOException, AiRefusedException {
        return switch (name) {
            case "name" -> json.oneOf(AiTool.class);
            case "description" -> json.text();
            case "parameters" -> json.skippedObject();
            case "strict" -> json.truth();
            default -> throw AiRefusedException.field();
        };
    }

    private ToolChoice toolChoice() throws IOException, AiRefusedException {
        return json.isText() ? json.oneOf(ToolRule.class) : namedTool(this::choiceField);
    }

    private Object choiceField(String name) throws IOException, AiRefusedException {
        require(name.equals("name"));
        return json.oneOf(AiTool.class);
    }

    /** The form of a definition and of a choice: "type", and "function" with these fields. */
    private AiTool namedTool(StrictJson.FieldReader reader) throws IOException, AiRefusedException {
        JsonFields fields = json.object(name -> toolField(name, reader));
        require(fields.has("type"));
        return fields.required("function", JsonFields.class).required("name", AiTool.class);
    }

    private Object toolField(String name, StrictJson.FieldReader reader)
            throws IOException, AiRefusedException {
        return switch (name) {
            case "type" -> json.oneOf(ToolType.class);
            case "function" -> json.object(reader);
            default -> throw AiRefusedException.field();
        };
    }
}
