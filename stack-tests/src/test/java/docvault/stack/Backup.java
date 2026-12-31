package docvault.stack;

import static java.nio.charset.StandardCharsets.ISO_8859_1;

import docvault.stack.Place.Kind;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Runs the backup job of the running stack, and takes a copy of the backup place as a thief does.
 * The offline key is only in the folder of the test. Nothing writes an opened dump to a disk.
 */
final class Backup {

    static final List<String> DATABASES = List.of("docvault", "keycloak");

    private static final String TOOLS = "ops-tools:local";

    private static final String SQL =
            """
            PGPASSWORD=$(cat /run/secrets/db_superuser) exec psql -X -q -w -At -v ON_ERROR_STOP=1 -c "$2" \
              "host=postgres.localhost user=postgres sslmode=verify-full sslrootcert=$PGSSLROOTCERT dbname=$1"
            """;

    private static final String PUT =
            """
            export RCLONE_CONFIG_S3_TYPE=s3 RCLONE_CONFIG_S3_PROVIDER=SeaweedFS
            export RCLONE_CONFIG_S3_ENDPOINT=$DOCVAULT_S3_ENDPOINT RCLONE_CONFIG_S3_ACCESS_KEY_ID=admin
            export RCLONE_CONFIG_S3_SECRET_ACCESS_KEY=$(cat /run/secrets/s3_admin)
            printf %s "$2" | rclone rcat --s3-no-check-bucket "s3:$1"
            """;

    private static final String COPY =
            """
            export RCLONE_CONFIG_S3_TYPE=s3 RCLONE_CONFIG_S3_PROVIDER=$DOCVAULT_BACKUP_S3_PROVIDER
            export RCLONE_CONFIG_S3_ENDPOINT=$DOCVAULT_BACKUP_S3_ENDPOINT
            export RCLONE_CONFIG_S3_ACCESS_KEY_ID=$DOCVAULT_BACKUP_S3_KEY_ID
            export RCLONE_CONFIG_S3_SECRET_ACCESS_KEY=$(cat /run/secrets/s3_backup)
            rclone copy "s3:$DOCVAULT_BACKUP_S3_BUCKET/" /copy/backup/
            rclone copy "s3:$DOCVAULT_BACKUP_S3_BUCKET_CONTROL/" /copy/backup-control/
            """;

    /** Tries each file of some folders as the key of each dump. */
    private static final String TRY =
            """
            cd /copy/backup/dumps
            for dump in */*.age; do
              for key in $(find "$@" -type f); do
                if age --decrypt --identity "$key" "$dump" >/dev/null 2>&1; then echo "$key $dump"; fi
              done
            done
            """;

    private final String project;

    private final Path folder;

    private final Path copy;

    /** The folder is empty. The job locks its dumps with a new key that this makes. */
    Backup(String project, Path folder) throws IOException {
        this.project = project;
        this.folder = folder;
        this.copy = Files.createDirectory(folder.resolve("copy"));
        Stack.write("secrets/backup_recipient", newKey("offline"));
        newKey("foreign");
    }

    /** Returns the public part. The private one is in a folder of this name. */
    private String newKey(String name) throws IOException {
        String key = Docker.run(tools(List.of(), "age-keygen"));
        Path file = Files.createDirectory(folder.resolve(name)).resolve("key");
        Files.createFile(
                file,
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        Files.writeString(file, key);
        return key.lines()
                .filter(line -> line.startsWith("# public key: "))
                .map(line -> line.substring("# public key: ".length()))
                .findFirst()
                .orElseThrow();
    }

    /** As the superuser of PostgreSQL. */
    void sql(String database, String statements) throws IOException {
        job(List.of(), "db-init", "bash", "-euc", SQL, "sql", database, statements);
    }

    /** Puts an object into a bucket of the live storage. */
    void put(String object, String content) throws IOException {
        job(List.of(), "db-init", "bash", "-euo", "pipefail", "-c", PUT, "put", object, content);
    }

    /** Runs the job to its good end and returns the ID of the run. */
    String run() throws IOException {
        return run(List.of());
    }

    /** The same with another program in the place of pg_dump. */
    String runWithPgDump(String script) throws IOException {
        Path program = folder.resolve("pg_dump");
        Files.writeString(program, script);
        Files.setPosixFilePermissions(program, PosixFilePermissions.fromString("rwx------"));
        return run(List.of("--volume", program + ":/usr/local/bin/pg_dump:ro"));
    }

    private String run(List<String> options) throws IOException {
        return job(options, "backup")
                .lines()
                .filter(line -> line.startsWith("run "))
                .map(line -> line.substring("run ".length()))
                .findFirst()
                .orElseThrow();
    }

    /** Copies all objects of the backup place and of the place of the delete list. */
    void takeCopy() throws IOException {
        job(List.of("--volume", copy + ":/copy"), "backup", "bash", "-euc", COPY);
    }

    /** Each file of the copy. */
    List<Place> files() throws IOException {
        try (Stream<Path> files = Files.walk(copy)) {
            return files.filter(Files::isRegularFile)
                    .map(file ->
                            new Place(
                                    Kind.BACKUP,
                                    copy.relativize(file).toString(),
                                    () -> Files.newInputStream(file)))
                    .toList();
        }
    }

    /** The dump as pg_dump made it. */
    InputStream opened(String run, String database) throws IOException {
        return open("age --decrypt --identity /key/key \"$1\"", run, database);
    }

    /** All statements of the dump, with the rows as text. */
    InputStream openedAsSql(String run, String database) throws IOException {
        return open("age --decrypt --identity /key/key \"$1\" | pg_restore -f -", run, database);
    }

    private InputStream open(String script, String run, String database) throws IOException {
        List<String> mounts =
                List.of(mount(copy, "/copy"), mount(folder.resolve("offline"), "/key"));
        String dump = "/copy/backup/" + dump(run, database);
        return Docker.open(
                false, tools(mounts, "bash", "-euo", "pipefail", "-c", script, "open", dump));
    }

    static String dump(String run, String database) {
        return "dumps/" + run + "/" + database + ".dump.age";
    }

    /**
     * Which keys open which dumps: lines with the file of a key, the run and the dump. It tries all
     * secrets of the server and the key of somebody else, and on wish the offline key.
     */
    List<String> openings(boolean withOfflineKey) throws IOException {
        List<String> mounts =
                new ArrayList<>(
                        List.of(
                                mount(copy, "/copy"),
                                mount(Stack.path("secrets"), "/server"),
                                mount(folder.resolve("foreign"), "/foreign")));
        List<String> words =
                new ArrayList<>(List.of("bash", "-euc", TRY, "try", "/server", "/foreign"));
        if (withOfflineKey) {
            mounts.add(mount(folder.resolve("offline"), "/offline"));
            words.add("/offline");
        }
        return Docker.run(tools(mounts, words.toArray(String[]::new))).lines().sorted().toList();
    }

    /** For whom a dump is locked: the kind of each receiver in the header of age. */
    List<String> receivers(String run, String database) throws IOException {
        Path file = copy.resolve("backup").resolve(dump(run, database));
        List<String> kinds = new ArrayList<>();
        try (BufferedReader header = Files.newBufferedReader(file, ISO_8859_1)) {
            String line = header.readLine();
            while (line != null && !line.startsWith("---")) {
                if (line.startsWith("-> ")) {
                    kinds.add(line.split(" ", 3)[1]);
                }
                line = header.readLine();
            }
        }
        return kinds;
    }

    /** Runs a service of compose.yml once, with its settings and secrets. */
    private String job(List<String> options, String service, String... command) throws IOException {
        return job(project, options, service, command);
    }

    static String job(String project, List<String> options, String service, String... command)
            throws IOException {
        List<String> words =
                new ArrayList<>(
                        List.of(
                                "compose",
                                "--progress",
                                "quiet",
                                "--project-name",
                                project,
                                "--file",
                                Stack.path("compose.yml").toString(),
                                "run",
                                "--rm",
                                "--no-deps",
                                "-T"));
        words.addAll(options);
        words.add(service);
        words.addAll(List.of(command));
        return Docker.run(words.toArray(String[]::new));
    }

    private static String mount(Path source, String target) {
        return "--volume=" + source + ":" + target + ":ro";
    }

    /** A container of ops-tools without a network and without a log. */
    private String[] tools(List<String> mounts, String... command) throws IOException {
        List<String> words =
                new ArrayList<>(
                        List.of(
                                "run",
                                "--rm",
                                "--pull=never",
                                "--log-driver=none",
                                "--network=none",
                                "--read-only",
                                "--user=" + Files.getAttribute(folder, "unix:uid")));
        words.addAll(mounts);
        words.add(TOOLS);
        words.addAll(List.of(command));
        return words.toArray(String[]::new);
    }
}
