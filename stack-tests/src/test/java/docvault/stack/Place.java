package docvault.stack;

import java.io.IOException;
import java.io.InputStream;

/** Something that can hold a marker, for example the log of one container. */
record Place(Kind kind, String name, Source source) {

    /** Places of one kind are read in the same way, so one control marker shows that it works. */
    enum Kind {
        /** What a container wrote to its output. */
        LOG,
        /** A file that a container wrote outside of its volumes. */
        LAYER,
        VOLUME,
        /** What Docker knows about a container: environment, labels, command, mounts. */
        SETTINGS
    }

    /** Opens the bytes of the place. A place that cannot be read to its end throws. */
    interface Source {
        InputStream open() throws IOException;
    }
}
