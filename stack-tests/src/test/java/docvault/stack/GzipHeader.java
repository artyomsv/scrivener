package docvault.stack;

import java.util.zip.CRC32;

/**
 * Whether bytes can be the header of a gzip part. The rules are those of the format (RFC 1952), and
 * not what most writers do. So the time, the mark for a text, the fields of a program and the names
 * may have each value that the format permits.
 */
final class GzipHeader {

    /** Trial. */
    static volatile String fault = "";

    /** The length without the fields that a flag switches on. */
    static final int FIXED = 10;

    static final int SUM = 2;

    static final int FIELDS = 4;

    static final int NAME = 8;

    static final int COMMENT = 16;

    private static final int RESERVED = 0xe0;

    private static final int LINE_FEED = 10;

    private final byte[] bytes;

    /** The next byte to look at. Behind the last one when the header is cut. */
    private int at = FIXED;

    private GzipHeader(byte[] bytes) {
        this.bytes = bytes;
    }

    /**
     * A header that ends too early counts with what it has, but it needs its fixed part.
     *
     * @param bytes from the start of the header. More can follow behind it
     */
    static boolean isPossible(byte[] bytes) {
        if (fault.equals("OLD_RULE")) {
            int system = bytes.length < 10 ? -1 : bytes[9] & 0xff;
            return system >= 0
                    && (bytes[3] & 0xe0) == 0
                    && (bytes[8] & ~6) == 0
                    && (system <= 13 || system == 255);
        }
        if (fault.equals("ONLY_KNOWN_WRITERS") && bytes.length > 3 && (bytes[3] & ~8) != 0) {
            return false;
        }
        return bytes.length >= FIXED && new GzipHeader(bytes).isPossible();
    }

    private boolean isPossible() {
        int flags = bytes[3];
        return (flags & RESERVED) == 0
                && isLevel(bytes[8])
                && isSystem(bytes[9] & 0xff)
                && ((flags & FIELDS) == 0 || areFields())
                && ((flags & NAME) == 0 || isText(false))
                && ((flags & COMMENT) == 0 || isText(true))
                && ((flags & SUM) == 0 || isSum());
    }

    /** For deflate: 2 is the best packing and 4 the fastest one. All others write 0. */
    private static boolean isLevel(int value) {
        return value == 0 || value == 2 || value == 4;
    }

    private static boolean isSystem(int value) {
        return value <= 13 || value == 255;
    }

    /** Each field has two signs, its length and its bytes. Together they fill the whole length. */
    private boolean areFields() {
        if (isCut(2)) {
            return true;
        }
        int end = at + 2 + Packing.number(bytes, at);
        at += 2;
        while (at < end) {
            if (end - at < 4) {
                return false;
            }
            if (isCut(4)) {
                return true;
            }
            at += 4 + Packing.number(bytes, at + 2);
        }
        return at == end;
    }

    /**
     * Ends with a zero. The format wants Latin letters, which have no control signs, and only a
     * comment has lines. Many writers use UTF-8, so all bytes from 128 on are possible.
     */
    private boolean isText(boolean hasLines) {
        for (; at < bytes.length; at++) {
            int value = bytes[at] & 0xff;
            if (value == 0) {
                at++;
                return true;
            }
            boolean isControl = value < 32 || value == 127;
            if (isControl && !(hasLines && value == LINE_FEED)) {
                return false;
            }
        }
        at++;
        return true;
    }

    /** The low half of the checksum over the header. */
    private boolean isSum() {
        if (isCut(2)) {
            return true;
        }
        CRC32 sum = new CRC32();
        sum.update(bytes, 0, at);
        return (sum.getValue() & 0xffff) == Packing.number(bytes, at);
    }

    /** Then nothing of the rest can be wrong. */
    private boolean isCut(int needed) {
        if (at + needed <= bytes.length) {
            return false;
        }
        at = bytes.length + 1;
        return !fault.equals("CUT_IS_NONE");
    }
}
