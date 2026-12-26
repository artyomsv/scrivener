package docvault.service.web;

import jakarta.inject.Singleton;

/** Measures time that has passed. It is no time of day. A bean, so that a test can move it. */
@Singleton
public class SteadyClock {

    public long nanoTime() {
        return System.nanoTime();
    }
}
