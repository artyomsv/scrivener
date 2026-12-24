package docvault.gateway;

import static docvault.gateway.StrictJson.require;

import docvault.gateway.AiAnswer.Called;
import docvault.gateway.AiAnswer.Use;
import java.io.IOException;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Reads the answer of the provider (docs/spec/04, section 19.4). Unlike a request, it can hold
 * fields that we do not know. They are left out.
 */
final class AiAnswerReader {

    static final String MASK = "***";

    private static final Pattern FINISH_REASON = Pattern.compile("[a-z_]{1,64}");

    private final StrictJson json;
    private final String key;
    private final List<Called> calls = new ArrayList<>();

    private AiAnswerReader(StrictJson json, String key) {
        this.json = json;
        this.key = key;
    }

    /** Empty if the answer is not readable. The key is masked wherever the provider repeats it. */
    static Optional<AiAnswer> read(byte[] body, String key) {
        try (StrictJson json = new StrictJson(body)) {
            return Optional.of(new AiAnswerReader(json, key).answer());
        } catch (IOException | AiRefusedException e) {
            return Optional.empty();
        }
    }

    private AiAnswer answer() throws IOException, AiRefusedException {
        JsonFields fields = json.document(this::answerField);
        JsonFields choice = fields.required("choices", JsonFields.class);
        JsonFields message = choice.required("message", JsonFields.class);
        require(message.has("role"));
        return new AiAnswer(
                message.optional("content", String.class),
                List.copyOf(calls),
                choice.optional("finish_reason", String.class),
                fields.optional("usage", JsonFields.class).flatMap(AiAnswerReader::use));
    }

    private Object answerField(String name) throws IOException, AiRefusedException {
        return switch (name) {
            case "choices" -> firstChoice();
            case "usage" -> json.isObject() ? json.object(this::usageField) : json.skip();
            default -> json.skip();
        };
    }

    private JsonFields firstChoice() throws IOException, AiRefusedException {
        List<JsonFields> first = new ArrayList<>();
        json.list(() -> {
            if (first.isEmpty()) {
                first.add(json.object(this::choiceField));
            } else {
                json.skip();
            }
        });
        return first.getFirst();
    }

    private Object choiceField(String name) throws IOException, AiRefusedException {
        return switch (name) {
            case "message" -> json.object(this::messageField);
            case "finish_reason" -> json.isNull() ? json.skip() : finishReason();
            default -> json.skip();
        };
    }

    private String finishReason() throws IOException, AiRefusedException {
        String reason = text();
        require(FINISH_REASON.matcher(reason).matches());
        return reason;
    }

    private Object messageField(String name) throws IOException, AiRefusedException {
        return switch (name) {
            case "role" -> {
                require(json.text().equals("assistant"));
                yield true;
            }
            case "content" -> json.isNull() ? json.skip() : text();
            case "tool_calls" ->
                    json.isNull() ? json.skip() : json.anyList(() -> calls.add(called()));
            default -> json.skip();
        };
    }

    private Called called() throws IOException, AiRefusedException {
        JsonFields fields = json.object(this::calledField);
        JsonFields function = fields.required("function", JsonFields.class);
        return new Called(
                fields.required("id", String.class),
                function.required("name", String.class),
                function.required("arguments", String.class));
    }

    private Object calledField(String name) throws IOException, AiRefusedException {
        return switch (name) {
            case "id" -> text();
            case "type" -> json.oneOf(AiRequestReader.ToolType.class);
            case "function" -> json.object(this::functionField);
            default -> json.skip();
        };
    }

    private Object functionField(String name) throws IOException, AiRefusedException {
        return switch (name) {
            case "name", "arguments" -> text();
            default -> json.skip();
        };
    }

    private Object usageField(String name) throws IOException, AiRefusedException {
        return switch (name) {
            case "prompt_tokens", "completion_tokens" -> tokens();
            default -> json.skip();
        };
    }

    /** A number in another form counts as missing. The answer itself is still good. */
    private Object tokens() throws IOException, AiRefusedException {
        if (!json.isWholeNumber()) {
            return json.skip();
        }
        BigInteger number = json.wholeNumber();
        boolean fits = number.signum() >= 0 && number.bitLength() < Long.SIZE;
        return fits ? number.longValueExact() : Boolean.FALSE;
    }

    private static Optional<Use> use(JsonFields usage) {
        Optional<Long> input = usage.optional("prompt_tokens", Long.class);
        Optional<Long> output = usage.optional("completion_tokens", Long.class);
        return input.isPresent() && output.isPresent()
                ? Optional.of(new Use(input.get(), output.get()))
                : Optional.empty();
    }

    private String text() throws IOException, AiRefusedException {
        return json.text().replace(key, MASK);
    }
}
