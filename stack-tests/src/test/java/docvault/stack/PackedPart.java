package docvault.stack;

import docvault.stack.Report.Reason;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.stream.IntStream;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * One packed part of a stream. It unpacks what it gets and gives the content to an own search. A
 * start of two bytes also comes by chance. So a part that is not certain and breaks is no fault,
 * and what it gave until then was searched.
 *
 * <p>A whole gzip header comes by chance too: three bytes of a number, and then zeros. A database
 * has many of these places. So a part that breaks at its start is a fault only when the bytes there
 * look packed. After more good bytes, or at the end of the stream, it is always one.
 *
 * <p>So a short part that breaks at its start can be missed. With 31 packed bytes, each one before
 * zeros was missed, and 26 of 100 before the rows of a database. With 45 bytes, no one before zeros
 * and 1 of 100 before rows. With 180 bytes, none. What came out before the break is searched, so a
 * miss hides only that somebody must look there, and never a marker that was found.
 */
final class PackedPart {

    /** More than the names and other fields of a ZIP or gzip header can need. */
    private static final int LONGEST_HEADER = 1 << 18;

    private static final int DEFLATED = 8;

    /** So many bytes after the header show whether they are packed. */
    static final int START = 64;

    /** Fewer bytes before zeros are more often numbers than a packed part. */
    static final int LEAST = 40;

    /** Other bytes seldom give content from so many bytes. Zeros can pass as a table of deflate. */
    static final int PROOF = 32;

    private final Packing packing;

    private final ByteSearch outer;

    private final Findings findings;

    private final boolean repeated;

    /** Where it starts in the bytes of its stream. */
    private final long at;

    /** The file of the place in which it starts. */
    private final String file;

    /** The first bytes after the header of a certain part. */
    private final byte[] start = new byte[START];

    private int started;

    /** It broke at its start, and START bytes are not there yet. */
    private boolean broken;

    private byte[] header = {};

    private boolean certain;

    private Inflater inflater;

    private ByteSearch inner;

    /** How many of the last bytes do not belong to this part, as far as it knows. */
    private int foreign;

    PackedPart(Packing packing, ByteSearch outer, Findings findings, boolean repeated, long at) {
        this.packing = packing;
        this.outer = outer;
        this.findings = findings;
        this.repeated = repeated;
        this.at = at;
        this.file = findings.file();
    }

    int foreign() {
        return foreign;
    }

    /** False when the part has ended. */
    boolean accept(byte[] bytes, int from, int length) {
        foreign = length;
        boolean open = read(bytes, from, length);
        if (open && certain && !broken) {
            foreign = 0;
        }
        return open;
    }

    private boolean read(byte[] bytes, int from, int length) {
        if (broken) {
            keepStart(bytes, from, length);
            return started < START || stop(faultIfPacked());
        }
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
        // One that is not certain is unpacked too, whatever its method says: nothing is hidden by
        // it.
        if (packing == Packing.ZIP && (!certain || !isDeflated())) {
            return false;
        }
        inflater = findings.inflater(packing);
        return unpack(header, end, header.length - end);
    }

    /** The stream ended before this part. */
    void cut() {
        stop(broken ? faultIfPacked() : faultIfCertain());
    }

    private Reason faultIfCertain() {
        return certain ? Reason.DAMAGED : null;
    }

    private void keepStart(byte[] bytes, int from, int length) {
        if (certain) {
            int size = Math.min(length, START - started);
            System.arraycopy(bytes, from, start, started, size);
            started += size;
        }
    }

    /** False when the part has ended. */
    private boolean breakOff() {
        boolean proven = inflater.getBytesWritten() > 0 && inflater.getBytesRead() >= PROOF;
        if (!certain || proven) {
            return stop(faultIfCertain());
        }
        broken = true;
        return started < START || stop(faultIfPacked());
    }

    /**
     * Packed bytes have many values. Numbers with zeros, texts and tables have few. The zeros at
     * the end are not of the part: behind a short one they would hide it.
     */
    private Reason faultIfPacked() {
        int size = started;
        while (size > 0 && start[size - 1] == 0) {
            size--;
        }
        boolean enough = started < START ? size > 0 : size >= LEAST;
        long values = IntStream.range(0, size).map(index -> start[index]).distinct().count();
        return enough && values * 8 >= size * 5L ? Reason.DAMAGED : null;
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
        keepStart(bytes, from, length);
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
            return breakOff();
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
            findings.fault(reason, packing + " at " + at + file + ", header " + headerText());
        }
    }

    /** Only the fields of a fixed length: no name, no comment and no content. */
    private String headerText() {
        int length = Math.min(header.length, packing.fixedHeader());
        return HexFormat.of().formatHex(header, 0, length);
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
