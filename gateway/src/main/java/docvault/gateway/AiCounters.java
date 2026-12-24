package docvault.gateway;

/**
 * What the AI calls of this unit used. It is complete when no call ended without the numbers of the
 * provider.
 */
record AiCounters(int calls, long inputTokens, long outputTokens, int refused, boolean complete) {

    static final AiCounters NONE = new AiCounters(0, 0, 0, 0, true);
}
