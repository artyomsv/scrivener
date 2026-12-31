package docvault.stack;

import java.io.IOException;

/**
 * Gives the running nginx of web another setting and takes it back. Its settings are a file in the
 * memory of the container, so no new image is needed. The caller must leave its old connections: a
 * process of nginx with the old settings ends only after them.
 */
final class PlantedProxy {

    /** Keeps an upload in a file before the service gets a byte. */
    static final String KEEPS_REQUESTS =
            "s/proxy_request_buffering off;/proxy_request_buffering on;/";

    /** Takes a download from the service as fast as it comes, and keeps the rest in a file. */
    static final String KEEPS_ANSWERS =
            "s/proxy_buffering off;/proxy_buffering on;/;"
                    + "s/proxy_max_temp_file_size 0;/proxy_max_temp_file_size 60m;/";

    /** Ends when no process with the old settings is left. */
    private static final String CHANGE =
            """
            workers() {
              for process in /proc/[0-9]*; do
                if grep -q '^nginx: worker' "$process/cmdline" 2>/dev/null; then echo "$process"; fi
              done
            }
            good=/tmp/TEST-good.conf
            [ -e "$good" ] || cp /tmp/nginx.conf "$good"
            sed "$1" "$good" >/tmp/nginx.conf
            if [ -n "$1" ] && cmp -s "$good" /tmp/nginx.conf; then echo "nothing changed" >&2; exit 1; fi
            old=$(workers)
            [ -n "$old" ]
            nginx -e stderr -c /tmp/nginx.conf -s reload
            tries=0
            for process in $old; do
              while [ -e "$process" ]; do
                tries=$((tries + 1))
                [ $tries -lt 200 ]
                sleep 0.1
              done
            done
            """;

    private PlantedProxy() {}

    static void change(Containers stack, String fault) throws IOException {
        Docker.run("exec", stack.web(), "sh", "-euc", CHANGE, "sh", fault);
    }

    static void takeBack(Containers stack) throws IOException {
        change(stack, "");
    }
}
