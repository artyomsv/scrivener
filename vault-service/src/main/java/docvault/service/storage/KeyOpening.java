package docvault.service.storage;

import docvault.crypto.KeyBytes;
import docvault.service.session.OpenVault;
import docvault.service.vault.LockedDataKey;

/** Opens the data key of a file. A test takes this place to see what becomes of the key. */
@FunctionalInterface
interface KeyOpening {

    /** The caller closes the key. */
    KeyBytes open(OpenVault vault, LockedDataKey row);
}
