package docvault.service.storage;

import docvault.service.db.Sql;
import docvault.service.storage.dao.InstallationDao;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Asks if both buckets are those of this installation, and opens or closes their guards
 * (docs/spec/02, section 12.4). Only one thread asks at a time.
 */
@Singleton
public class OwnBuckets {

    /** The row of the database. */
    interface Memory {

        Installation read();

        /** True when the database knows a file of any vault, also a deleted one. */
        boolean hasFiles();

        /** Both buckets have their marker now. */
        void setMarked();

        /**
         * As {@link #setMarked}, when this instance has just seen that both buckets were unused.
         * Only then may the deletion of files without a row start without a person.
         */
        void setMarkedAsNew();

        static Memory in(Sql sql, InstallationDao dao) {
            return new Memory() {
                @Override
                public Installation read() {
                    return sql.asWorker(dao::read);
                }

                @Override
                public boolean hasFiles() {
                    return sql.asWorker(dao::hasFiles);
                }

                @Override
                public void setMarked() {
                    sql.asWorker(dao::setMarked);
                }

                @Override
                public void setMarkedAsNew() {
                    sql.asWorker(dao::setMarkedAsNew);
                }
            };
        }
    }

    private final Memory memory;
    private final Supplier<List<MarkedBucket>> buckets;

    /** Those that gave a list of versions since the start. */
    private final Set<BucketRole> listed = EnumSet.noneOf(BucketRole.class);

    /** Kept when both buckets have their marker. It changes only while the service is off. */
    private Optional<Installation> known = Optional.empty();

    /** The start checks open the storage and the pools later, so each question asks for them. */
    @Inject
    OwnBuckets(Sql sql, InstallationDao dao, Storage storage) {
        this(Memory.in(sql, dao), storage::buckets);
    }

    OwnBuckets(Memory memory, Supplier<List<MarkedBucket>> buckets) {
        this.memory = memory;
        this.buckets = buckets;
    }

    /**
     * Gives the first fault, or nothing when both buckets are ours. At the first start of an
     * installation it writes the markers.
     */
    public Optional<StoreFault> ask() {
        Installation own = known.orElseGet(memory::read);
        List<MarkedBucket> all = buckets.get();
        Map<MarkedBucket, Optional<StoreFault>> answers = answers(all, own);
        if (!own.isMarked()) {
            boolean isNew = false;
            // A database with files is not new, so its empty bucket is a wrong or a lost one.
            if (firstFault(answers).isPresent() && !memory.hasFiles() && markFirst(all, own)) {
                answers = answers(all, own);
                isNew = true;
            }
            Optional<StoreFault> fault = firstFault(answers);
            if (fault.isPresent()) {
                // One bucket with a marker stays empty until the other one has it too. Else a
                // stop between the two could not heal.
                all.forEach(bucket -> bucket.answered(fault));
                return fault;
            }
            if (isNew || own != null) {
                memory.setMarkedAsNew();
            } else {
                memory.setMarked();
            }
        }
        known = Optional.of(new Installation(own.id(), true));
        answers.forEach(MarkedBucket::answered);
        return firstFault(answers);
    }

    private Map<MarkedBucket, Optional<StoreFault>> answers(
            List<MarkedBucket> all, Installation own) {
        Map<MarkedBucket, Optional<StoreFault>> answers = new LinkedHashMap<>();
        for (MarkedBucket bucket : all) {
            answers.put(bucket, answer(bucket, own));
        }
        return answers;
    }

    private Optional<StoreFault> answer(MarkedBucket bucket, Installation own) {
        try {
            if (state(bucket, own) != FoundMarker.Answer.OURS) {
                return Optional.of(StoreFault.WRONG_BUCKET);
            }
            if (!listed.contains(bucket.role())) {
                bucket.requireVersions();
                listed.add(bucket.role());
            }
            return Optional.empty();
        } catch (ObjectStoreException e) {
            return Optional.of(e.fault());
        }
    }

    private static FoundMarker.Answer state(MarkedBucket bucket, Installation own) {
        return bucket.marker().to(new BucketMarker(own.id(), bucket.role()));
    }

    /** The first fault in the order of the buckets. */
    private static Optional<StoreFault> firstFault(
            Map<MarkedBucket, Optional<StoreFault>> answers) {
        return answers.values().stream().flatMap(Optional::stream).findFirst();
    }

    /**
     * Looks at both buckets before it writes into one of them.
     *
     * @return false when a person has to look
     */
    private static boolean markFirst(List<MarkedBucket> all, Installation own) {
        try {
            for (MarkedBucket bucket : all) {
                FoundMarker.Answer state = state(bucket, own);
                boolean isFree =
                        state == FoundMarker.Answer.MISSING || state == FoundMarker.Answer.OURS;
                if (!isFree || !bucket.isUnused()) {
                    return false;
                }
            }
            for (MarkedBucket bucket : all) {
                bucket.writeFirst(new BucketMarker(own.id(), bucket.role()));
            }
            return true;
        } catch (ObjectStoreException e) {
            return false;
        }
    }
}
