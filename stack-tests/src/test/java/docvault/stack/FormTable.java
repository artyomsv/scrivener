package docvault.stack;

import java.util.Arrays;
import java.util.Collection;

/** The forms of all markers, by a number that comes from their last four bytes. */
final class FormTable {

    private static final int BITS = 16;

    private static final MarkerForm[] NONE = {};

    private final MarkerForm[][] slots = new MarkerForm[1 << BITS][];

    private final int longest;

    FormTable(Collection<Marker> markers) {
        Arrays.fill(slots, NONE);
        int length = 0;
        for (Marker marker : markers) {
            for (MarkerForm form : MarkerForms.of(marker)) {
                int slot = slot(form.lastFour());
                MarkerForm[] others = slots[slot];
                slots[slot] = Arrays.copyOf(others, others.length + 1);
                slots[slot][others.length] = form;
                length = Math.max(length, form.length());
            }
        }
        longest = length;
    }

    int longest() {
        return longest;
    }

    /** Forms that can end with these four bytes. The caller compares all their bytes. */
    MarkerForm[] endingWith(int lastFour) {
        return slots[slot(lastFour)];
    }

    /** Spreads numbers that differ only in some bits. */
    private static int slot(int lastFour) {
        return (lastFour * 0x9E3779B1) >>> (32 - BITS);
    }
}
