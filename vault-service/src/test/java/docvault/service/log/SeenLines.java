package docvault.service.log;

import io.vertx.core.json.JsonObject;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Reads along what the service writes, for the message of a red test. Each line also goes where it
 * went before. LogLines keeps the lines for itself and waits for the end of each request.
 */
public final class SeenLines extends OutputStream {

    private final ByteArrayOutputStream seen = new ByteArrayOutputStream();
    private final PrintStream before = System.out;
    private final PrintStream own = new PrintStream(this, true, StandardCharsets.UTF_8);

    private SeenLines() {}

    public static SeenLines start() {
        SeenLines lines = new SeenLines();
        System.setOut(lines.own);
        return lines;
    }

    /** Another test thread can have changed the output since the start, and then it stays. */
    public void end() {
        if (own.equals(System.out)) {
            System.setOut(before);
        }
    }

    @Override
    public void write(int letter) {
        write(new byte[] {(byte) letter}, 0, 1);
    }

    @Override
    public void write(byte[] text, int start, int length) {
        before.write(text, start, length);
        seen.write(text, start, length);
    }

    @Override
    public void flush() {
        before.flush();
    }

    /** The codes in the lines of this event. Empty when the service wrote no such line here. */
    public List<String> codesOf(String event) {
        String name = "\"event\":\"" + event + "\"";
        return seen.toString(StandardCharsets.UTF_8)
                .lines()
                .filter(line -> line.startsWith("{") && line.contains(name))
                .map(line -> new JsonObject(line).getString("failureCode"))
                .toList();
    }

    /** How many lines hold this text, for a mark that must not be there. */
    public long linesWith(String text) {
        return seen.toString(StandardCharsets.UTF_8)
                .lines()
                .filter(line -> line.contains(text))
                .count();
    }
}
