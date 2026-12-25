package docvault.crypto;

import java.util.List;
import java.util.UUID;

/**
 * The unlock methods that can open the vault key, for the check value of part 01, section 6.2.
 * Times and labels are not in it. The order of the given list does not matter.
 *
 * @param epoch the epoch of the vault
 */
public record MethodList(UUID vaultId, int epoch, List<Method> methods) {

    private static final int PUBLIC_KEY_SIZE = 32;

    /** README, section 9.3. The names are in the check value, so they never change. */
    public enum Kind {
        VAULT_CODE,
        RECOVERY_KEY
    }

    /** README, section 9.3. The names are in the check value, so they never change. */
    public enum State {
        /** Has no key and opens nothing, so the list refuses it. */
        UNTESTED,
        ENROLLED,
        ACTIVE
    }

    /** Sorts by the ID as unsigned bytes and refuses a method that is there twice. */
    public MethodList {
        methods = methods.stream().sorted((a, b) -> compareUnsigned(a.id, b.id)).toList();
        if (methods.stream().map(method -> method.id).distinct().count() != methods.size()) {
            throw new IllegalArgumentException("A method is in the list twice");
        }
    }

    /** One method in state {@code ENROLLED} or {@code ACTIVE}. */
    public static final class Method {

        private final UUID id;
        private final Kind kind;
        private final State state;
        private final byte[] publicKey;
        private final int epoch;

        /**
         * One row of the table.
         *
         * @param publicKey 32 bytes
         * @param epoch the epoch in the row of the method
         */
        public Method(UUID id, Kind kind, State state, byte[] publicKey, int epoch) {
            if (state == State.UNTESTED) {
                throw new IllegalArgumentException("An untested method is never in the list");
            }
            if (publicKey.length != PUBLIC_KEY_SIZE) {
                throw new IllegalArgumentException(
                        "A public key has "
                                + PUBLIC_KEY_SIZE
                                + " bytes and not "
                                + publicKey.length);
            }
            this.id = id;
            this.kind = kind;
            this.state = state;
            this.publicKey = publicKey.clone();
            this.epoch = epoch;
        }
    }

    /** The bytes that the check value is made over. */
    byte[] message() {
        Encoding message =
                Encoding.of(Label.METHOD_LIST).id(vaultId).integer(epoch).integer(methods.size());
        for (Method method : methods) {
            message.id(method.id)
                    .text(method.kind.name())
                    .text(method.state.name())
                    .bytes(method.publicKey)
                    .integer(method.epoch);
        }
        return message.toBytes();
    }

    /** {@link UUID#compareTo} compares signed numbers. */
    private static int compareUnsigned(UUID a, UUID b) {
        int first = Long.compareUnsigned(a.getMostSignificantBits(), b.getMostSignificantBits());
        return first != 0
                ? first
                : Long.compareUnsigned(a.getLeastSignificantBits(), b.getLeastSignificantBits());
    }
}
