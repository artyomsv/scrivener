package docvault.stack;

import java.util.ArrayList;
import java.util.List;

/**
 * Looks for all forms in a stream of any size. It gets the bytes in parts and keeps only the last
 * ones, so a form on the border of two parts is found. It also opens each packed part, wherever it
 * starts, and searches its content while it comes.
 */
final class ByteSearch {

    private static final int STEP = 8192;

    private final FormTable forms;

    private final Findings findings;

    private final int depth;

    /** Whether this content also comes on another way, which reports the faults. */
    private final boolean repeated;

    /** First the end of the bytes before, then the new ones. */
    private final byte[] window;

    private final byte[] unpacked = new byte[STEP];

    private final List<PackedPart> parts = new ArrayList<>();

    private int kept;

    private int lastFour;

    /** The position of the first byte of the window in the whole stream. */
    private long before;

    /** The end of the bytes of the window that surely belong to a packed part. */
    private int covered;

    ByteSearch(FormTable forms, Findings findings) {
        this(forms, findings, 0, false);
    }

    private ByteSearch(FormTable forms, Findings findings, int depth, boolean repeated) {
        this.forms = forms;
        this.findings = findings;
        this.depth = depth;
        this.repeated = repeated;
        this.window = new byte[forms.longest() + STEP];
    }

    /** The search in what a part of this stream holds, or null when it is too deep. */
    ByteSearch inner(boolean again) {
        return findings.isTooDeep(depth + 1)
                ? null
                : new ByteSearch(forms, findings, depth + 1, again);
    }

    /** All parts of this stream unpack into it, one after the other. */
    byte[] unpacked() {
        return unpacked;
    }

    void accept(byte[] bytes, int from, int length) {
        int end = from + length;
        for (int next = from; next < end; ) {
            int size = Math.min(STEP, end - next);
            System.arraycopy(bytes, next, window, kept, size);
            search(kept, kept + size);
            int all = kept + size;
            kept = Math.min(all, forms.longest());
            System.arraycopy(window, all - kept, window, 0, kept);
            before += all - kept;
            next += size;
        }
    }

    /** The stream has no more bytes. */
    void end() {
        parts.forEach(PackedPart::cut);
        parts.clear();
    }

    private void search(int from, int to) {
        covered = from;
        parts.removeIf(part -> !feed(part, from, to));
        for (int index = from; index < to; index++) {
            lastFour = (lastFour << 8) | (window[index] & 0xff);
            for (MarkerForm form : forms.endingWith(lastFour)) {
                if (form.endsAt(window, index + 1)) {
                    findings.hit(form);
                }
            }
            Packing packing = Packing.startingWith(lastFour);
            if (packing != null) {
                boolean again = repeated || index < covered;
                int start = index + 1 - packing.start();
                PackedPart part = new PackedPart(packing, this, findings, again, before + start);
                if (feed(part, start, to)) {
                    parts.add(part);
                }
            }
        }
    }

    /**
     * A packed part can hold another one as it is, but with bytes of its own in between. So the
     * inner one looks damaged here, and it comes again when the outer one is unpacked.
     */
    private boolean feed(PackedPart part, int from, int to) {
        boolean open = part.accept(window, from, to - from);
        covered = Math.max(covered, to - part.foreign());
        return open;
    }
}
