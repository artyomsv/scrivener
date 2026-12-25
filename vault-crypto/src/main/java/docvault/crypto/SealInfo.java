package docvault.crypto;

/** Writes the HPKE {@code info} of each seal context by the table of part 01, section 4.2. */
final class SealInfo {

    private SealInfo() {}

    static byte[] of(SealContext context) {
        return switch (context) {
            case SealContext.Method method ->
                    Encoding.of(Label.SEAL_METHOD)
                            .u8(Suite1.FORMAT_VERSION)
                            .u8(Suite1.SUITE)
                            .id(method.vaultId())
                            .id(method.methodId())
                            .integer(method.epoch())
                            .toBytes();
            case SealContext.JobPacket packet ->
                    Encoding.of(Label.SEAL_JOB_PACKET)
                            .u8(Suite1.FORMAT_VERSION)
                            .u8(Suite1.SUITE)
                            .id(packet.vaultId())
                            .id(packet.jobId())
                            .integer(packet.attempt())
                            .text(packet.podUid())
                            .toBytes();
        };
    }
}
