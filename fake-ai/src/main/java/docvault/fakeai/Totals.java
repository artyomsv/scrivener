package docvault.fakeai;

/**
 * What the server counted.
 *
 * @param requests all requests that arrived, also refused ones
 * @param answers answers of the script that were used
 * @param inputTokens sum of the input tokens in the used answers
 * @param outputTokens sum of the output tokens in the used answers
 */
public record Totals(int requests, int answers, long inputTokens, long outputTokens) {}
