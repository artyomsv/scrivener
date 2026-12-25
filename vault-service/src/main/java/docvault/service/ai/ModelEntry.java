package docvault.service.ai;

import java.util.List;

/** One model as the configuration writes it. A missing value is an empty text. */
record ModelEntry(
        String name,
        List<String> uses,
        String contextTokens,
        String outputTokenField,
        String maxOutputTokens,
        String sendTemperature,
        String answerFormat,
        String images,
        String thinks,
        String charsPerToken,
        Price price) {

    record Price(
            String inputMicrosPerMillion,
            String outputMicrosPerMillion,
            String source,
            String observedAt) {}
}
