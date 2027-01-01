package docvault.stack;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The file storage of a stolen copy.
 *
 * @param locked the wanted files of the vaults, by their names in the storage
 * @param others what else the storage knows: the list of each bucket with the metadata of its
 *     files, and the small files that belong to no vault
 */
// holds content
record StolenFiles(Map<UUID, byte[]> locked, List<byte[]> others) {

    /** Lines with "file", a name and its content, or with "other" and a content. */
    private static final String COPY =
            """
            export RCLONE_CONFIG_S3_TYPE=s3 RCLONE_CONFIG_S3_PROVIDER=SeaweedFS
            export RCLONE_CONFIG_S3_ENDPOINT=$DOCVAULT_S3_ENDPOINT RCLONE_CONFIG_S3_ACCESS_KEY_ID=admin
            export RCLONE_CONFIG_S3_SECRET_ACCESS_KEY=$(cat /run/secrets/s3_admin)
            mkdir /tmp/copy
            buckets=$(rclone lsf --dirs-only s3:)
            for bucket in $buckets; do
              list=$(rclone lsjson --recursive --files-only --metadata "s3:$bucket" | base64 -w0)
              echo "other $list"
              rclone copy --max-size 1M --filter '- /o/**' "s3:$bucket" "/tmp/copy/$bucket"
            done
            find /tmp/copy -type f -print0 | while IFS= read -r -d '' file; do
              echo "other $(base64 -w0 "$file")"
            done
            for name; do
              content=$(rclone cat "s3:vault/o/$name" | base64 -w0)
              echo "file $name $content"
            done
            """;

    static StolenFiles of(String project, Collection<UUID> names) throws IOException {
        List<String> command = new ArrayList<>(List.of("bash", "-euo", "pipefail", "-c", COPY));
        command.add("copy");
        names.forEach(name -> command.add(name.toString()));
        String lines = Backup.job(project, List.of(), "db-init", command.toArray(String[]::new));
        StolenFiles files = new StolenFiles(new HashMap<>(), new ArrayList<>());
        for (String line : lines.lines().toList()) {
            String[] words = line.split(" ", -1);
            byte[] content = Base64.getDecoder().decode(words[words.length - 1].getBytes(UTF_8));
            if (words[0].equals("file")) {
                files.locked().put(UUID.fromString(words[1]), content);
            } else {
                files.others().add(content);
            }
        }
        return files;
    }

    @Override
    public String toString() {
        return "StolenFiles[" + locked.size() + ", " + others.size() + "]";
    }
}
