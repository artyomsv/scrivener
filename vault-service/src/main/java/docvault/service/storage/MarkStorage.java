package docvault.service.storage;

import docvault.service.db.Sql;
import docvault.service.db.WorkerSql;
import docvault.service.log.CodeField;
import docvault.service.log.Field;
import docvault.service.log.IdField;
import docvault.service.log.LogEvent;
import docvault.service.log.NumberField;
import docvault.service.log.SafeLog;
import docvault.service.storage.dao.InstallationDao;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The command "mark-storage" (docs/spec/02, section 12.4). It shows what the buckets are, and with
 * "--real" it makes them those of this installation. A person decides this, for example after a
 * restore.
 */
public final class MarkStorage {

    /** The variables of the service. */
    private record Settings(Map<String, String> environment)
            implements StorageConfig, StorageConfig.Buckets {

        private Optional<String> value(String name) {
            return Optional.ofNullable(environment.get("DOCVAULT_STORAGE_" + name))
                    .filter(value -> !value.isBlank());
        }

        @Override
        public Optional<String> endpoint() {
            return value("ENDPOINT");
        }

        @Override
        public Optional<String> region() {
            return value("REGION");
        }

        @Override
        public Optional<Path> ca() {
            return value("CA").map(Path::of);
        }

        @Override
        public Optional<String> keyId() {
            return value("KEY_ID");
        }

        @Override
        public Optional<Path> secretFile() {
            return value("SECRET_FILE").map(Path::of);
        }

        @Override
        public Buckets buckets() {
            return this;
        }

        @Override
        public Optional<String> vault() {
            return value("BUCKETS_VAULT");
        }

        @Override
        public Optional<String> control() {
            return value("BUCKETS_CONTROL");
        }

        /** The other variables hold no secret, but nobody needs them in a text. */
        @Override
        public String toString() {
            return "Settings";
        }
    }

    private MarkStorage() {}

    /** Gives the exit code: 0 when it looked, or when both buckets are ours now. */
    public static int run(Map<String, String> environment, List<String> words) {
        Optional<MarkWish> wish = MarkWish.parse(words);
        if (wish.isEmpty()) {
            return failed(MarkFault.COMMAND_NOT_VALID);
        }
        Optional<Sql> sql = WorkerSql.of(environment);
        if (sql.isEmpty()) {
            return failed(MarkFault.DATABASE_CONFIG_NOT_VALID);
        }
        Storage storage = new Storage(new Settings(environment));
        try {
            return storage.open()
                    ? run(
                            OwnBuckets.Memory.in(sql.get(), new InstallationDao()),
                            storage.buckets(),
                            wish.get())
                    : failed(MarkFault.STORAGE_CONFIG_NOT_VALID);
        } finally {
            storage.close();
        }
    }

    static int run(OwnBuckets.Memory memory, List<MarkedBucket> buckets, MarkWish wish) {
        try {
            return mark(memory, buckets, wish);
        } catch (ObjectStoreException e) {
            return failed(e.fault());
        } catch (RuntimeException e) {
            return failed(MarkFault.DATABASE_REFUSED);
        }
    }

    private static int mark(OwnBuckets.Memory memory, List<MarkedBucket> buckets, MarkWish wish) {
        Installation own = memory.read();
        List<MarkedBucket> open = new ArrayList<>();
        boolean isPermitted = true;
        boolean hasOtherFiles = false;
        for (MarkedBucket bucket : buckets) {
            FoundMarker found = bucket.marker();
            FoundMarker.Answer state = found.to(new BucketMarker(own.id(), bucket.role()));
            Optional<FileSign> other = Optional.empty();
            if (state != FoundMarker.Answer.OURS) {
                open.add(bucket);
                other = otherFiles(bucket);
            }
            show(own, bucket, found, state, other);
            hasOtherFiles |= other.isPresent();
            isPermitted &= isPermitted(bucket, found, state, wish);
        }
        if (!wish.isReal()) {
            return 0;
        }
        if (!isPermitted) {
            return failed(StoreFault.WRONG_BUCKET);
        }
        if (hasOtherFiles) {
            return failed(MarkFault.OTHER_FILES);
        }
        open.forEach(bucket -> bucket.write(new BucketMarker(own.id(), bucket.role())));
        // The buckets can have files that an empty database does not know.
        memory.setMarkedAsNew();
        SafeLog.info(LogEvent.STORAGE_MARKED, new NumberField(NumberField.Name.COUNT, open.size()));
        return 0;
    }

    /**
     * The person repeats what is in the marker, so nobody takes over a live bucket by mistake. No
     * word permits the marker of the other role: then two names changed places, and with new
     * markers both guards would open in front of the wrong bucket.
     */
    private static boolean isPermitted(
            MarkedBucket bucket, FoundMarker found, FoundMarker.Answer state, MarkWish wish) {
        return switch (state) {
            case OURS, MISSING -> true;
            case UNREADABLE -> wish.permits(MarkWish.UNREADABLE);
            case FOREIGN ->
                    found.marker()
                            .filter(marker -> marker.role() == bucket.role())
                            .filter(marker -> wish.permits(marker.installation().toString()))
                            .isPresent();
        };
    }

    /**
     * Without a marker, only the files can say that two names changed places. No word permits them:
     * a person corrects the names or takes the files away.
     */
    private static Optional<FileSign> otherFiles(MarkedBucket bucket) {
        return Arrays.stream(FileSign.values())
                .filter(sign -> !sign.belongsTo(bucket.role()))
                .filter(bucket::holds)
                .findFirst();
    }

    private static void show(
            Installation own,
            MarkedBucket bucket,
            FoundMarker found,
            FoundMarker.Answer state,
            Optional<FileSign> other) {
        List<Field> fields = new ArrayList<>();
        fields.add(new CodeField(CodeField.Name.BUCKET, bucket.role()));
        fields.add(new CodeField(CodeField.Name.MARKER, state));
        fields.add(new IdField(IdField.Name.INSTALLATION_ID, own.id()));
        found.marker()
                .ifPresent(marker -> {
                    fields.add(new IdField(IdField.Name.MARKER_ID, marker.installation()));
                    fields.add(new CodeField(CodeField.Name.MARKER_BUCKET, marker.role()));
                });
        other.ifPresent(sign -> fields.add(new CodeField(CodeField.Name.OTHER_FILES, sign)));
        fields.add(new NumberField(NumberField.Name.COUNT, bucket.countFiles()));
        SafeLog.info(LogEvent.STORAGE_MARKER_SEEN, fields.toArray(Field[]::new));
    }

    private static int failed(Enum<?> fault) {
        SafeLog.error(
                LogEvent.STORAGE_MARK_FAILED,
                null,
                new CodeField(CodeField.Name.FAILURE_CODE, fault));
        return 1;
    }
}
