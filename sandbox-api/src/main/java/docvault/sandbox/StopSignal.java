package docvault.sandbox;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** A switch that is set once and stays set. It tells an arm to stop waiting for a sandbox. */
public final class StopSignal {

    private final CountDownLatch open = new CountDownLatch(1);

    public void set() {
        open.countDown();
    }

    public boolean isSet() {
        return open.getCount() == 0;
    }

    /** Waits until the switch is set, max this time. The answer says if it is set. */
    public boolean await(Duration max) throws InterruptedException {
        return open.await(max.toNanos(), TimeUnit.NANOSECONDS);
    }
}
