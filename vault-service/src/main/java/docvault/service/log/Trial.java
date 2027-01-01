package docvault.service.log;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Only for the trial: the number of the one planted fault of this run. */
public final class Trial {

    private static final int FAULT = read();

    private Trial() {}

    private static int read() {
        try {
            return Integer.parseInt(Files.readString(Path.of("/var/tmp/trial-fault")).strip());
        } catch (IOException e) {
            return 0;
        }
    }

    public static boolean is(int fault) {
        return FAULT == fault;
    }
}
