package docvault.service.storage;

import docvault.service.db.Sql;
import docvault.service.storage.dao.FileCheckDao;
import docvault.service.storage.dao.InstallationDao;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/** The questions of {@link UnknownFiles} to the database. */
interface GarbageRows {

    Instant now();

    /** Those of these names that a row has. */
    Set<ObjectName> known(List<ObjectName> names);

    boolean hasStored();

    GarbageState state();

    /** Stops the deletion until a person has looked, and takes the last permission back. */
    void stop();

    /** Permits only so many files from now on. A lower permission stays. */
    void lowerPermission(int permitted);

    /** The whole bucket was counted now. */
    void setCounted();

    /** True when the last full count is older than this. */
    boolean isCountLate(Duration age);

    /** Each question is a transaction of its own, so none is open while S3 works. */
    record InDatabase(Sql sql, FileCheckDao files, InstallationDao installation)
            implements GarbageRows {

        @Override
        public Instant now() {
            return sql.asWorker(files::now);
        }

        @Override
        public Set<ObjectName> known(List<ObjectName> names) {
            return sql.asWorker(tx -> files.known(tx, names));
        }

        @Override
        public boolean hasStored() {
            return sql.asWorker(files::hasStored);
        }

        @Override
        public GarbageState state() {
            return sql.asWorker(installation::garbage);
        }

        @Override
        public void stop() {
            sql.asWorker(installation::stopGarbage);
        }

        @Override
        public void lowerPermission(int permitted) {
            sql.asWorker(tx -> installation.lowerPermission(tx, permitted));
        }

        @Override
        public void setCounted() {
            sql.asWorker(installation::setGarbageCounted);
        }

        @Override
        public boolean isCountLate(Duration age) {
            return sql.asWorker(tx -> installation.isGarbageCountLate(tx, age));
        }
    }
}
