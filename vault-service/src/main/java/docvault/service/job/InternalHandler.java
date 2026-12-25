package docvault.service.job;

import java.io.IOException;

/** The work of one route. It runs on a virtual thread, so it may wait. It must send the answer. */
@FunctionalInterface
interface InternalHandler {

    void handle(InternalCall call) throws IOException;
}
