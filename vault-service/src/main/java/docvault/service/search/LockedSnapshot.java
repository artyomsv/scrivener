package docvault.service.search;

import docvault.service.vault.LockedRecord;

/**
 * The saved index of a vault as it is stored.
 *
 * @param paddedBytes the size of all its files in S3
 * @param record its ID is the one of the vault
 */
public record LockedSnapshot(long paddedBytes, LockedRecord record) {}
