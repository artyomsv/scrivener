package docvault.text;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import org.junit.jupiter.api.Test;

/** TEST- planted fault: a fast test that needs Docker. */
class PlantedDockerTest {

    @Test
    void plantedAsksDocker() throws IOException, InterruptedException {
        Process docker = new ProcessBuilder("docker", "info").inheritIO().start();

        assertEquals(0, docker.waitFor(), "TEST- Docker does not answer");
    }
}
