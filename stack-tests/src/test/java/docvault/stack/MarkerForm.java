package docvault.stack;

import java.util.Arrays;

/** The bytes of a marker in one form, for example as Base64 of UTF-16. */
final class MarkerForm {

    private final Marker marker;

    private final String name;

    private final byte[] bytes;

    MarkerForm(Marker marker, String name, byte[] bytes) {
        this.marker = marker;
        this.name = name;
        this.bytes = bytes.clone();
    }

    Marker marker() {
        return marker;
    }

    String name() {
        return name;
    }

    byte[] bytes() {
        return bytes.clone();
    }

    int length() {
        return bytes.length;
    }

    /** The last four bytes as one number. The search looks for them first. */
    int lastFour() {
        int last = 0;
        for (int index = bytes.length - 4; index < bytes.length; index++) {
            last = (last << 8) | (bytes[index] & 0xff);
        }
        return last;
    }

    /** Whether the bytes of the window before this end are the bytes of the form. */
    boolean endsAt(byte[] window, int end) {
        int start = end - bytes.length;
        return start >= 0 && Arrays.equals(window, start, end, bytes, 0, bytes.length);
    }
}
