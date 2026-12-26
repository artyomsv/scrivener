package docvault.service.vault;

/** The vault key of one epoch, sealed to the public key of an unlock method. */
@SuppressWarnings("ArrayRecordComponent") // Nobody compares these records, and nobody writes here.
public record SealedVaultKey(byte[] publicKey, byte[] sealedKey, int epoch) {}
