package docvault.crypto;

/** Secrets for tests. All of them are counting bytes, as in part 01, section 21.2. */
final class Samples {

    private Samples() {}

    static byte[] counting(int first, int size) {
        byte[] bytes = new byte[size];
        for (int at = 0; at < size; at++) {
            bytes[at] = (byte) (first + at);
        }
        return bytes;
    }
}
