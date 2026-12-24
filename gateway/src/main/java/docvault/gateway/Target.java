package docvault.gateway;

import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.io.InputStream;

/** Gets each call that passed the route check, and answers it. */
@FunctionalInterface
interface Target {

    /**
     * Read the body to its end before a long wait: until then, the clock of the request runs. An
     * exception closes the connection without an answer, or in the middle of it.
     */
    void handle(Route route, HttpExchange exchange, InputStream body) throws IOException;
}
