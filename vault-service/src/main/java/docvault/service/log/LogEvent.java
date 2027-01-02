package docvault.service.log;

import java.util.Locale;

/** All events that this service can write. The log holds the name in lower case. */
public enum LogEvent {
    SERVICE_STARTED,
    START_REFUSED,

    /** Only in a test of Quarkus: an image would not start here. */
    START_WARNED,

    MIGRATE_ENDED,
    MIGRATE_FAILED,
    RELEASE_FILE_REFUSED,
    INSTANCE_LOCK_WAITS,
    INSTANCE_LOCK_TAKEN,
    INSTANCE_LOCK_LOST,

    /** S3 does not answer, or not as it should. The service runs on and is not ready. */
    STORAGE_AWAY,

    STORAGE_BACK,

    /** The three of the command "mark-storage". */
    STORAGE_MARKER_SEEN,

    STORAGE_MARKED,
    STORAGE_MARK_FAILED,
    REQUEST_ENDED,

    /** Only for a fault of our own, with the class of its cause. */
    REQUEST_FAILED,
    JOB_CLAIMED,
    JOB_ENDED,
    INTAKE_ENDED,
    SECURITY_ALARM,
    DATABASE_FAULT,
    AI_PROVIDER_OFF,
    AI_PROVIDER_WARNED,

    /** An answer of a pack broke a rule. This is a fault of the pack, not of the user. */
    PACK_ANSWER_REFUSED,

    IDEMPOTENCY_PURGE_FAILED,

    /** Some deletions of a round did not get on. The next round tries them again. */
    DELETION_RUN_FAILED,

    /** The number of files that the daily work deleted. Without one there is no line. */
    OBJECT_PURGE_ENDED,

    /** Some files are left. The next round tries them again. */
    OBJECT_PURGE_FAILED,

    /**
     * A write failed, and its row could not be marked. If it is still WRITING, the purge takes it.
     */
    OBJECT_GIVE_UP_FAILED,

    /** How many files of the bucket have no row. */
    OBJECT_GARBAGE_COUNTED,

    /** A person must look first: too many files have no row, or nobody could count them. */
    OBJECT_GARBAGE_STOPPED,

    /** Nobody could count them for some days. It comes together with the line before. */
    OBJECT_GARBAGE_NOT_COUNTED,

    /** The number of files without a row that are gone now. */
    OBJECT_GARBAGE_DELETED,

    /** S3 did not confirm a deletion. The next round tries it again. */
    OBJECT_GARBAGE_FAILED,

    /** The two of the command "release-garbage". */
    OBJECT_GARBAGE_RELEASED,

    OBJECT_GARBAGE_RELEASE_FAILED,

    /** The four of the command "confirm-delete-list". One entry has its target in this database. */
    DELETE_LIST_TARGET,

    /** The numbers of one type, and at the end those of the whole list. */
    DELETE_LIST_SEEN,

    DELETE_LIST_CONFIRMED,
    DELETE_LIST_REFUSED,

    /** The daily look at the whole list: its entries, and how many of them are false. */
    DELETE_LIST_CHECKED,

    /** The same look could not read the list, or one entry of it, with the reason. */
    DELETE_LIST_NOT_CHECKED,

    /** The database is a restored one, and the service is not ready, with the reason. */
    AFTER_RESTORE_WAITS,

    /** The number of records that the service deletes again. */
    AFTER_RESTORE_PLANNED,

    /** So many targets of this type are there again, and only their users can delete them. */
    AFTER_RESTORE_LEFT_OUT,

    AFTER_RESTORE_ENDED,

    /** A person came back from Keycloak and is not logged in, with the reason. */
    LOGIN_REFUSED,

    /** The client that deletes a login has no scope for the admin API, so it cannot delete one. */
    ACCOUNTS_SCOPE_MISSING,

    /** Keycloak gave no token, with the reason. So nobody knows if the scope is there. */
    ACCOUNTS_SCOPE_NOT_CHECKED,

    /** One try to delete the login of a deleted account did not end, with the reason. */
    ACCOUNT_LOGIN_NOT_DELETED,

    /** After a logout, or in SessionSweep. The rows stay, and a later round of it deletes them. */
    SESSION_END_FAILED,

    /** The key is overwritten, but somebody who should know it had a fault. */
    VAULT_CLOSE_FAILED,

    /**
     * The label and the number of an unlock method cannot be opened. The user can write them again.
     */
    METHOD_CONTENT_DAMAGED,

    /** The same for the name and the persons of a vault. The line does not say of which one. */
    VAULT_CONTENT_DAMAGED,

    /** A year cannot be opened. The other years of the vault can. */
    PERIOD_CONTENT_DAMAGED,

    /** A request could not open some records of this type. The line has their number and no ID. */
    RECORD_CONTENT_DAMAGED,

    /**
     * Some records did not open when a document went. Only their number. A document of these keeps
     * its mark. A copy whose upload is one of these can not take the place, but its mark moves.
     */
    DOCUMENT_MARKS_NOT_READ,

    /** The vault key of an older record is gone. Nobody may write over the record. */
    OLD_KEY_MISSING,

    /** One short piece of work of a key change, with its rows and its time. */
    KEY_CHANGE_STEP_ENDED,

    /** It comes again after a pause. Nothing of this step is stored. */
    KEY_CHANGE_STEP_FAILED,

    /** With the reason. The alarm has its own line. */
    KEY_CHANGE_STOPPED,

    /** An alarm: a newer build wrote a record, or somebody changed it. Nothing is written over. */
    RECORD_FORMAT_UNKNOWN,

    /** Somebody put a record below another row in the database. No alarm rule looks at it yet. */
    RECORD_MOVED,

    /** A record of a library. Only LibraryLog writes it. */
    LIBRARY;

    String code() {
        return name().toLowerCase(Locale.ROOT);
    }
}
