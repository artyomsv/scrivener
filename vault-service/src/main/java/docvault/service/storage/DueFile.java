package docvault.service.storage;

/** A file that somebody marked for deletion and whose time has come. */
public record DueFile(ObjectId id, ObjectName name) {}
