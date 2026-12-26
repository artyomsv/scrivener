package docvault.service.storage;

import docvault.service.vault.LockedDataKey;

/** A stored file with its locked data key, read in one statement. */
public record KeyedObject(StoredObject object, LockedDataKey key) {}
