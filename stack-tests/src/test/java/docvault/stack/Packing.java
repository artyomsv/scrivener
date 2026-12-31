package docvault.stack;

import java.util.zip.Inflater;

/**
 * The packed forms that the search opens. Each starts with some known bytes. Bare deflate data has
 * no such start, so it is found only inside of these three.
 */
enum Packing {
    GZIP(3, 10) {
        @Override
        int headerLength(byte[] header) {
            if (header.length < fixedHeader()) {
                return MORE;
            }
            int flags = header[3];
            int end = 10;
            if ((flags & 4) != 0) {
                end = header.length < 12 ? header.length + 1 : 12 + number(header, 10);
            }
            for (int texts = Integer.bitCount(flags & 24); texts > 0; texts--) {
                while (end < header.length && header[end] != 0) {
                    end++;
                }
                end++;
            }
            end += flags & 2;
            return end <= header.length ? end : MORE;
        }

        // Flags, compression level and system have only a few values, so random bytes make no
        // header.
        // Three random bytes before zeros do: PackedPart looks at the bytes after the header too.
        @Override
        boolean isCertain(byte[] header) {
            int system = header.length < 10 ? -1 : header[9] & 0xff;
            return system >= 0
                    && (header[3] & 0xe0) == 0
                    && (header[8] & ~6) == 0
                    && (system <= 13 || system == 255);
        }
    },

    ZIP(4, 30) {
        @Override
        int headerLength(byte[] header) {
            if (header.length < fixedHeader()) {
                return MORE;
            }
            int end = 30 + number(header, 26) + number(header, 28);
            return end <= header.length ? end : MORE;
        }

        // Four fixed bytes also come by chance. So each other byte that is there must be possible
        // too. A header that is cut counts with what it has.
        @Override
        boolean isCertain(byte[] header) {
            for (int at = start(); at < Math.min(header.length, 10); at++) {
                if (!isPossibleInZip(at, header[at] & 0xff)) {
                    return false;
                }
            }
            return true;
        }
    },

    /** The deflate data of HTTP, PDF and PostgreSQL. Its start has only two bytes. */
    ZLIB(2, 2) {
        @Override
        int headerLength(byte[] header) {
            return 0;
        }

        @Override
        boolean isCertain(byte[] header) {
            return false;
        }
    };

    static final int MORE = -1;

    /** Version 6.3 of the format, the newest one. */
    private static final int NEWEST_ZIP = 63;

    private final int start;

    private final int fixedHeader;

    Packing(int start, int fixedHeader) {
        this.start = start;
        this.fixedHeader = fixedHeader;
    }

    /** The length of the header without its names and other fields. */
    int fixedHeader() {
        return fixedHeader;
    }

    /** The number of the known bytes. */
    int start() {
        return start;
    }

    /** The length of all before the packed data, or MORE when the header has not ended yet. */
    abstract int headerLength(byte[] header);

    /** Whether this is surely a packed part. One that is not may be any bytes. */
    abstract boolean isCertain(byte[] header);

    /** Java reads the header of ZLIB itself, and then also compares the checksum at the end. */
    Inflater inflater() {
        return new Inflater(this != ZLIB);
    }

    /** The packing that starts with the last of these four bytes, or null. */
    static Packing startingWith(int lastFour) {
        // Deflate with its largest or a smaller window, no dictionary, and the check number
        if ((lastFour & 0x8f20) == 0x0800 && (lastFour & 0xffff) % 31 == 0) {
            return ZLIB;
        }
        if ((lastFour & 0xffffff) == 0x1f8b08) {
            return GZIP;
        }
        return lastFour == 0x504b0304 ? ZIP : null;
    }

    /**
     * The rules of the format (APPNOTE of PKWARE), and not what most writers do. So these stay
     * possible: version 0 or a system in the version (old writers), the bits that PKWARE keeps for
     * itself, a password, and each number of a method below 256, also one that nobody has yet.
     */
    private static boolean isPossibleInZip(int at, int value) {
        return switch (at) {
            case 4 -> value <= NEWEST_ZIP || value > 0;
            case 8 -> value <= 99;
            // Which system made the file: 0 to 19, and one more that Info-ZIP added
            case 5 -> value <= 19 || value == 30;
            // The bits 7 to 10 of the flags have no meaning
            case 6 -> (value & 0x80) == 0;
            case 7 -> (value & 0x07) == 0;
            case 9 -> value == 0;
            default -> true;
        };
    }

    static int number(byte[] bytes, int at) {
        return (bytes[at] & 0xff) | ((bytes[at + 1] & 0xff) << 8);
    }
}
