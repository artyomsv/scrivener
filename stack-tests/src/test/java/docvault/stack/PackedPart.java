package docvault.stack;

import docvault.stack.Report.Reason;
import java.util.Arrays;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * One packed part of a stream. It unpacks what it gets and gives the content to an own search. A
 * start of two bytes also comes by chance. So a part that is not certain and breaks is no fault,
 * and what it gave until then was searched.
 */
final class PackedPart {

    /** More than the names and other fields of a ZIP or gzip header can need. */
    private static final int LONGEST_HEADER = 1 << 18;

    private static final int DEFLATED = 8;

    private final Packing packing;

    private final ByteSearch outer;

    private final Findings findings;

    private final boolean repeated;

    private byte[] header = {};

    private boolean certain;

    private Inflater inflater;

    private ByteSearch inner;

    /** How many of the last bytes do not belong to this part, as far as it knows. */
    private int foreign;

    PackedPart(Packing packing, ByteSearch outer, Findings findings, boolean repeated) {
        this.packing = packing;
        this.outer = outer;
        this.findings = findings;
        this.repeated = repeated;
    }

    int foreign() {
        return foreign;
    }

    /** False when the part has ended. */
    boolean accept(byte[] bytes, int from, int length) {
        foreign = length;
        boolean open = read(bytes, from, length);
        if (open && certain) {
            foreign = 0;
        }
        return open;
    }

    private boolean read(byte[] bytes, int from, int length) {
        if (inflater != null) {
            return unpack(bytes, from, length);
        }
        if (packing == Packing.ZLIB) {
            inflater = findings.inflater(packing);
            return unpack(bytes, from, length);
        }
        int before = header.length;
        header = Arrays.copyOf(header, before + length);
        System.arraycopy(bytes, from, header, before, length);
        certain = packing.isCertain(header);
        int end = packing.headerLength(header);
        if (end == Packing.MORE) {
            return header.length < LONGEST_HEADER || stop(faultIfCertain());
        }
        if (packing == Packing.ZIP && !isDeflated()) {
            return false;
        }
        inflater = findings.inflater(packing);
        return unpack(header, end, header.length - end);
    }

    /** The stream ended before this part. */
    void cut() {
        stop(faultIfCertain());
    }

    private Reason faultIfCertain() {
        return certain ? Reason.DAMAGED : null;
    }

    /** A stored part stands in the stream as it is, so the outer search sees its content. */
    private boolean isDeflated() {
        boolean locked = (header[6] & 1) != 0;
        int method = Packing.number(header, 8);
        if (locked || (method != 0 && method != DEFLATED)) {
            fault(Reason.CLOSED);
            return false;
        }
        return method == DEFLATED;
    }

    private boolean unpack(byte[] bytes, int from, int length) {
        inflater.setInput(bytes, from, length);
        byte[] content = outer.unpacked();
        long before = inflater.getBytesWritten();
        try {
            int size;
            do {
                before = inflater.getBytesWritten();
                size = inflater.inflate(content);
                if (size > 0 && !search(content, size)) {
                    return stop(null);
                }
            } while (size > 0);
        } catch (DataFormatException e) {
            int lastGood = Math.toIntExact(inflater.getBytesWritten() - before);
            if (lastGood > 0) {
                search(content, lastGood);
            }
            return stop(faultIfCertain());
        }
        if (inflater.finished()) {
            if (certain) {
                foreign = inflater.getRemaining();
            }
            boolean unseen = inner == null && inflater.getBytesWritten() > 0;
            return stop(unseen ? Reason.TOO_DEEP : null);
        }
        return inflater.needsInput() || stop(faultIfCertain());
    }

    private boolean search(byte[] content, int size) {
        if (!findings.mayUnpack(size)) {
            return false;
        }
        if (inner == null) {
            inner = outer.inner(repeated);
        }
        if (inner != null) {
            inner.accept(content, 0, size);
        }
        return true;
    }

    private void fault(Reason reason) {
        if (!repeated) {
            findings.fault(reason);
        }
    }

    /** Always false: the part has ended. The reason is null when this is no fault. */
    private boolean stop(Reason reason) {
        if (reason != null) {
            fault(reason);
        }
        if (inner != null) {
            inner.end();
        }
        if (inflater != null) {
            findings.giveBack(packing, inflater);
            inflater = null;
        }
        return false;
    }
}
