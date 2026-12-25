package docvault.crypto;

import java.io.IOException;

/**
 * A part of a locked stream did not open, or the stream has a wrong end. It is the {@link
 * NotOpened.Reason#NOT_OPENED} of a stream: a reader can only throw an {@link IOException}. A fault
 * of the source itself is another exception.
 */
public final class StreamNotOpened extends IOException {

    private static final long serialVersionUID = 1L;

    StreamNotOpened() {
        super(NotOpened.Reason.NOT_OPENED.name());
    }
}
