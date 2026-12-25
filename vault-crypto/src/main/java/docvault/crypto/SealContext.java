package docvault.crypto;

import java.util.UUID;

/**
 * What a sealed value is bound to: one record for each row of part 01, section 4.2. Opening works
 * only with the same values. A caller cannot forget a field, because each record asks for all of
 * them.
 */
public sealed interface SealContext {

    /**
     * The vault key, sealed to the public key of an unlock method.
     *
     * @param epoch the epoch of the vault key
     */
    record Method(UUID vaultId, UUID methodId, int epoch) implements SealContext {}

    /**
     * The job packet, sealed to the public key of the sandbox of one attempt.
     *
     * @param podUid the pod that proved who it is, or an empty text without such a proof
     */
    record JobPacket(UUID vaultId, UUID jobId, int attempt, String podUid) implements SealContext {}
}
