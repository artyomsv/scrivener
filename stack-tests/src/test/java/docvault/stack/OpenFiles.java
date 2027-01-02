package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.stack.Place.Kind;
import java.io.IOException;

/**
 * The open files of all processes of a running container. A program can delete the name of a file
 * and still write into it, as nginx does with its temporary files. No folder shows such a file.
 */
final class OpenFiles {

    /**
     * First another process makes a file with the control marker, deletes its name and keeps it
     * open. Then the script prints each open file. It leaves out pipes, sockets and the files of
     * the image, which nobody can change. A process that nobody may look into is a fault, but not
     * one that has ended and waits for its parent (state Z): it has no open file. A process that
     * Docker just starts, such as a health check, can be closed for a moment. So the script looks
     * again for 2 seconds. The second word is "deleted" when only files without a name count.
     */
    private static final String READ =
            """
            open_files() {
              if [ "$2" != deleted ]; then ls "$1/fd"; return; fi
              links=$(ls -l "$1/fd") || return 1
              printf '%s\\n' "$links" | sed -n 's/^.* \\([0-9][0-9]*\\) -> .*(deleted)$/\\1/p'
            }
            sh -c 'exec 3>"$1"; printf %s "$2" >&3; rm "$1"; exec sleep 60' sh /tmp/TEST-open "$1" \\
              >/dev/null 2>&1 &
            holder=$!
            trap 'kill $holder; wait $holder || :' EXIT
            tries=0
            until [ -e /proc/$holder/fd/3 ] && ! [ -e /tmp/TEST-open ]; do
              tries=$((tries + 1))
              [ $tries -lt 100 ]
              sleep 0.1
            done
            image=$(stat -c %d /)
            for process in /proc/[0-9]*; do
              tries=0
              until files=$(open_files "$process" "$2" 2>/dev/null); do
                [ -d "$process" ] || continue 2
                grep -q '^State:[[:space:]]*Z' "$process/status" && continue 2
                tries=$((tries + 1))
                [ $tries -lt 20 ] || { echo "nobody may look into $process" >&2; exit 1; }
                sleep 0.1
              done
              for file in $files; do
                file=$process/fd/$file
                [ -f "$file" ] || continue
                [ "$(stat -L -c %d "$file" 2>/dev/null)" != "$image" ] || continue
                cat "$file" 2>/dev/null || [ ! -e "$file" ] || exit 1
              done
            done
            """;

    private OpenFiles() {}

    static Place of(String container, Marker control) throws IOException {
        return of(container, control, "all");
    }

    /**
     * Only the files without a name. For a program whose files are in a volume: the search reads
     * the volume, and so each file that has a name.
     */
    static Place deletedOf(String container, Marker control) throws IOException {
        return of(container, control, "deleted");
    }

    private static Place of(String container, Marker control, String which) throws IOException {
        String isFixed =
                Docker.run("inspect", "--format", "{{.HostConfig.ReadonlyRootfs}}", container);
        assertEquals("true", isFixed.strip(), "nobody can write into the files of the image");
        return new Place(
                Kind.LAYER,
                nameOf(container),
                () ->
                        Docker.open(
                                false,
                                "exec",
                                container,
                                "sh",
                                "-euc",
                                READ,
                                "sh",
                                control.text(),
                                which));
    }

    static String nameOf(String container) throws IOException {
        return Docker.nameOf(container) + ": open files";
    }
}
