package docvault.service.ai;

import java.time.LocalDate;

/**
 * What a model costs, in whole micro-CHF per million tokens.
 *
 * @param source the page with the price
 * @param observedAt the day on which a person read it
 */
public record ModelPrice(
        long inputMicrosPerMillion,
        long outputMicrosPerMillion,
        String source,
        LocalDate observedAt) {}
