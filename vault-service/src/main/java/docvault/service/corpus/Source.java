package docvault.service.corpus;

/**
 * One official source. Each signature of its versions holds these fields, so they do not change.
 *
 * @param jurisdiction a country, or a country and its part, for example CH-ZH
 */
public record Source(
        SourceId id, String publisher, String title, String url, String jurisdiction) {}
