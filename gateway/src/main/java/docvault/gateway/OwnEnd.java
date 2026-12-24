package docvault.gateway;

import java.time.Duration;

/** Ends the program after its time, also if the runner is dead. */
final class OwnEnd {

    private OwnEnd() {}

    static void after(Duration life, Runnable end) {
        Thread.ofPlatform()
                .daemon()
                .name("own-end")
                .start(() -> {
                    try {
                        Thread.sleep(life);
                    } catch (InterruptedException e) {
                        // Nobody interrupts this thread. If it happens, the end comes now.
                    }
                    end.run();
                });
    }
}
