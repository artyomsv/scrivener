package docvault.stack;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** The files of the vaults in the storage of a running stack. */
final class Storage {

    private static final String LIST =
            """
            export RCLONE_CONFIG_S3_TYPE=s3 RCLONE_CONFIG_S3_PROVIDER=SeaweedFS
            export RCLONE_CONFIG_S3_ENDPOINT=$DOCVAULT_S3_ENDPOINT RCLONE_CONFIG_S3_ACCESS_KEY_ID=admin
            export RCLONE_CONFIG_S3_SECRET_ACCESS_KEY=$(cat /run/secrets/s3_admin)
            exec rclone lsf --files-only s3:vault/o/
            """;

    private Storage() {}

    /** The names as the rows of the database have them. */
    static Set<String> names(String project) throws IOException {
        return Backup.job(project, List.of(), "db-init", "bash", "-euc", LIST)
                .lines()
                .collect(Collectors.toSet());
    }
}
