package docvault.stack;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.Arrays;

/**
 * Follows a tar stream, as Docker gives the files of a container, and knows the name of the file at
 * each place. So a person who gets a finding can look at this file. It gets the bytes in parts. A
 * stream that is no tar has no names.
 */
final class TarNames {

    private static final int BLOCK = 512;

    private static final int NAME = 100;

    private static final int SIZE = 124;

    private static final int MARK = 257;

    private static final int PREFIX = 345;

    private final byte[] header = new byte[BLOCK];

    private int filled;

    /** The bytes until the next header. */
    private long left;

    private String name = "";

    /** The file of the bytes that {@link #follow} took last. */
    String current() {
        return name;
    }

    /** Takes some of these bytes, all of one header or of one file, and says how many. */
    int follow(byte[] bytes, int from, int length) {
        if (left > 0) {
            int part = Math.toIntExact(Math.min(left, length));
            left -= part;
            return part;
        }
        int part = Math.min(BLOCK - filled, length);
        System.arraycopy(bytes, from, header, filled, part);
        filled += part;
        if (filled == BLOCK) {
            filled = 0;
            readHeader();
        }
        return part;
    }

    private void readHeader() {
        if (text(MARK, 5).equals("ustar")) {
            String folder = text(PREFIX, 155);
            name = (folder.isEmpty() ? "" : folder + "/") + text(0, NAME);
            long size = size();
            left = (size + BLOCK - 1) / BLOCK * BLOCK;
            return;
        }
        name = "";
        // Two empty blocks are the end of a tar. Other bytes belong to something else.
        left = isEmpty() ? 0 : Long.MAX_VALUE;
    }

    /** With digits, and for a very large file as a plain number with a mark in its first bit. */
    private long size() {
        if (header[SIZE] < 0) {
            long size = 0;
            for (int at = SIZE + 4; at < SIZE + 12; at++) {
                size = (size << 8) | (header[at] & 0xff);
            }
            return size;
        }
        String digits = text(SIZE, 12).strip();
        return digits.isEmpty() ? 0 : Long.parseLong(digits, 8);
    }

    private boolean isEmpty() {
        return Arrays.equals(header, new byte[BLOCK]);
    }

    private String text(int from, int length) {
        int end = from;
        while (end < from + length && header[end] != 0) {
            end++;
        }
        return new String(header, from, end - from, UTF_8);
    }
}
