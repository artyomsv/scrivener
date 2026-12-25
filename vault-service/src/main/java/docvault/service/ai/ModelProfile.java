package docvault.service.ai;

import java.math.BigDecimal;

/**
 * How a model differs from others (docs/spec/06, section 2.3). It travels in the job packet.
 *
 * @param maxOutputTokens the cap of one call. For a model that thinks, it covers the thinking too
 * @param charsPerToken a careful estimate for German text
 */
public record ModelProfile(
        String modelName,
        int contextTokens,
        OutputTokenField outputTokenField,
        int maxOutputTokens,
        boolean sendTemperature,
        AnswerFormat answerFormat,
        boolean images,
        boolean thinks,
        BigDecimal charsPerToken) {}
