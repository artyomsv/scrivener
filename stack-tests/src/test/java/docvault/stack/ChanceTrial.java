package docvault.stack;

import docvault.stack.Place.Kind;
import docvault.stack.Report.Reason;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/** Only a trial: how many numbers of a real volume would look like a gzip header. */
final class ChanceTrial {

    private static final int AFTER = 4096;

    private ChanceTrial() {}

    static String measure(Place volume) throws IOException {
        Path file = Files.createTempFile("TEST-volume", "");
        try (InputStream bytes = volume.source().open()) {
            Files.copy(bytes, file, StandardCopyOption.REPLACE_EXISTING);
        }
        try (FileChannel channel = FileChannel.open(file)) {
            MappedByteBuffer all = channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size());
            return measure(all);
        } finally {
            Files.delete(file);
        }
    }

    private static String measure(MappedByteBuffer all) {
        BitSet seen = new BitSet(1 << 24);
        BitSet seen8 = new BitSet(1 << 16);
        List<Integer> first = new ArrayList<>();
        List<String> real = new ArrayList<>();
        long headers = 0;
        for (int at = 0; at + AFTER < all.limit(); at++) {
            int system = all.get(at + 9) & 0xff;
            boolean certain =
                    (all.get(at + 3) & 0xe0) == 0
                            && (all.get(at + 8) & ~6) == 0
                            && (system <= 13 || system == 255);
            int three =
                    ((all.get(at) & 0xff) << 16)
                            | ((all.get(at + 1) & 0xff) << 8)
                            | (all.get(at + 2) & 0xff);
            if (three == 0x1f8b08) {
                byte[] header = new byte[10];
                all.get(at, header);
                real.add(at + "=" + HexFormat.of().formatHex(header) + "/" + certain);
            }
            if (certain) {
                headers++;
                if (!seen.get(three)) {
                    seen.set(three);
                    first.add(at);
                    if ((three & 0xff) == 8) {
                        seen8.set(three >> 8);
                    }
                }
            }
        }
        int step = Math.max(1, first.size() / 20_000);
        int tried = 0;
        int faults = 0;
        for (int index = 0; index < first.size(); index += step) {
            byte[] part = new byte[AFTER];
            all.get(first.get(index), part);
            part[0] = 0x1f;
            part[1] = (byte) 0x8b;
            part[2] = 8;
            tried++;
            Place place = new Place(Kind.LOG, "TEST", () -> new ByteArrayInputStream(part));
            Report report = new MarkerSearch(Map.of()).search(List.of(place), List.of(MARKER));
            if (report.faults().stream().anyMatch(fault -> fault.reason() == Reason.DAMAGED)) {
                faults++;
            }
        }
        return "RATE size=%d headers=%d distinct=%d distinct08=%d tried=%d faults=%d real=%s"
                .formatted(
                        all.limit(),
                        headers,
                        seen.cardinality(),
                        seen8.cardinality(),
                        tried,
                        faults,
                        real);
    }

    private static final Marker MARKER = Marker.fresh("trial");
}
