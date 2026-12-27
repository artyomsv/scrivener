package docvault.service.storage;

import java.time.Duration;

/**
 * An original file that was never complete. It takes space until the purge deletes it.
 *
 * @param left the time until the purge may take it
 */
public record WaitingFile(long paddedBytes, Duration left) {}
