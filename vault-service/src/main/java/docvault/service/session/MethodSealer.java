package docvault.service.session;

import docvault.crypto.MethodList;
import docvault.service.vault.MethodId;

/** What a vault key does for the unlock methods of its vault. It never gives the key out. */
public interface MethodSealer {

    /** Seals the vault key to the public key of a method. */
    byte[] sealTo(byte[] publicKey, MethodId method);

    /** The value that proves that this service wrote the list (docs/spec/01, section 6.2). */
    byte[] methodListCheck(MethodList list);

    /** Compares in constant time. */
    boolean isMethodListCheck(MethodList list, byte[] check);
}
