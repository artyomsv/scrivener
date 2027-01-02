package docvault.text;

import java.time.Duration;
import org.junit.jupiter.api.Test;

/** TEST- planted fault: a fast test that does not end. */
class PlantedHangTest {

    @Test
    void plantedNeverEnds() throws InterruptedException {
        Thread.sleep(Duration.ofHours(1));
    }
}
