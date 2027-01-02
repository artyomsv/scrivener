package docvault.service.storage;

import java.util.List;

/**
 * The names of the delete list.
 *
 * @param files the oldest ones first
 * @param otherKeys how many keys below "deleted/" have another form
 */
public record DeleteListNames(List<DeleteListFile> files, int otherKeys) {}
