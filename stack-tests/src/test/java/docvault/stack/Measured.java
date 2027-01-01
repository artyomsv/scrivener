package docvault.stack;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Numbers of a run for its log, which ci/search-stack.sh prints. They show that a search looked at
 * the right moment, and how many bytes it read. Never a content or a name of a user.
 */
final class Measured {

    private static final List<String> LINES = new CopyOnWriteArrayList<>();

    private Measured() {}

    static void note(String line) {
        LINES.add(line);
    }

    static void write() throws IOException {
        Stack.write("measured", String.join("\n", LINES) + "\n");
    }

    /** The same place. Each reading of it notes its number of bytes. */
    static Place counted(Place place) {
        return new Place(
                place.kind(), place.name(), () -> new Counted(place, place.source().open()));
    }

    private static final class Counted extends FilterInputStream {

        private final Place place;

        private long bytes;

        Counted(Place place, InputStream content) {
            super(content);
            this.place = place;
        }

        @Override
        public int read(byte[] target, int offset, int count) throws IOException {
            int got = super.read(target, offset, count);
            bytes += Math.max(got, 0);
            return got;
        }

        @Override
        public void close() throws IOException {
            super.close();
            note("searched: " + place.kind() + " " + place.name() + ", " + bytes + " bytes");
        }
    }
}
