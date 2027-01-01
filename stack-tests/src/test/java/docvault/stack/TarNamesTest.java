package docvault.stack;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.stack.Place.Kind;
import docvault.stack.Report.Reason;
import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The name of the file in which a finding is, from the headers of a tar stream. */
@Tag("search")
@Covers("NFR-62")
class TarNamesTest {

    private static final byte[] LOCKED = locked();

    private static final byte[] TAR =
            Packed.join(
                    file("TEST-folder", "", new byte[0]),
                    file("TEST-1", "TEST-folder", new byte[512]),
                    file("TEST-2", "", new byte[700]),
                    file("TEST-3", "TEST-folder", Packed.join(new byte[600], LOCKED)),
                    new byte[1024]);

    private static byte[] locked() {
        byte[] zip = Packed.zipOfOne("TEST".getBytes(UTF_8));
        zip[6] |= 1;
        return zip;
    }

    /** The first and the last byte of each content, whatever the size of the read parts is. */
    @Test
    void eachByteHasTheNameOfItsFile() {
        for (int size : List.of(1, 511, 512, 513, 5000)) {
            assertEquals("TEST-folder/TEST-1", nameAt(1024, size));
            assertEquals("TEST-folder/TEST-1", nameAt(1535, size));
            assertEquals("TEST-2", nameAt(2048, size));
            assertEquals("TEST-2", nameAt(3071, size));
            assertEquals("TEST-folder/TEST-3", nameAt(3584, size));
            assertEquals("", nameAt(TAR.length - 1, size));
        }
    }

    private static String nameAt(int place, int size) {
        TarNames names = new TarNames();
        int from = 0;
        while (from <= place) {
            from += names.follow(TAR, from, Math.min(size, TAR.length - from));
        }
        return names.current();
    }

    @Test
    void aFindingNamesTheFile() {
        String where =
                search(TAR).stream()
                        .filter(fault -> fault.reason() == Reason.CLOSED)
                        .map(Report.Fault::where)
                        .findFirst()
                        .orElseThrow();

        assertTrue(where.contains(" in TEST-folder/TEST-3, header 504b0304"), where);
    }

    /** A log or the settings of a container. */
    @Test
    void aStreamThatIsNoTarHasNoName() {
        String where =
                search(Packed.join(new byte[900], LOCKED)).stream()
                        .filter(fault -> fault.reason() == Reason.CLOSED)
                        .map(Report.Fault::where)
                        .findFirst()
                        .orElseThrow();

        assertTrue(where.startsWith("ZIP at 900, header 504b0304"), where);
    }

    private static Set<Report.Fault> search(byte[] bytes) {
        Place place = new Place(Kind.VOLUME, "TEST", () -> new ByteArrayInputStream(bytes));
        return new MarkerSearch(Map.of())
                .search(List.of(place), List.of(Marker.fresh("tar")))
                .faults();
    }

    /** A header and the content, filled up to whole blocks. */
    private static byte[] file(String name, String folder, byte[] content) {
        byte[] header = new byte[512];
        put(header, 0, name);
        put(header, 124, "%011o".formatted(content.length));
        put(header, 257, "ustar");
        put(header, 345, folder);
        return Packed.join(header, content, new byte[(512 - content.length % 512) % 512]);
    }

    private static void put(byte[] header, int at, String text) {
        byte[] bytes = text.getBytes(UTF_8);
        System.arraycopy(bytes, 0, header, at, bytes.length);
    }
}
