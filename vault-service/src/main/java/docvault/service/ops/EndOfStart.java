package docvault.service.ops;

import docvault.service.log.LibraryLog;
import io.quarkus.vertx.http.HttpsServerStart;
import jakarta.enterprise.event.ObservesAsync;
import jakarta.inject.Singleton;

/**
 * The moment after which no message of a library is written any more (docs/spec/09, section 16.3).
 * It comes with the open public port or with the first request, whichever is first. No vault can
 * open before a request.
 */
@Singleton
public class EndOfStart {

    private volatile boolean reached;

    void portIsOpen(@ObservesAsync HttpsServerStart event) {
        reach();
    }

    /** Only the first call has work. A second caller waits until the first one is ready. */
    public void reach() {
        if (reached) {
            return;
        }
        synchronized (this) {
            if (!reached) {
                LibraryLog.takeOver();
                reached = true;
            }
        }
    }
}
