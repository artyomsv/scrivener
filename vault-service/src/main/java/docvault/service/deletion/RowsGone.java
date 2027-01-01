package docvault.service.deletion;

/**
 * A transaction with new running deletion tasks has ended well. The next round then starts at once
 * and not after the pause.
 */
public record RowsGone() {}
