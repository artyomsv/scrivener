package docvault.service.ops;

/**
 * A flag for a function that is not finished.
 *
 * @param name the last part of the key docvault.features.name, in lower case with hyphens
 * @param since the day on which the flag was added, for example 1970-01-01
 * @param reason what is not finished
 */
public record Feature(String name, String since, String reason) {}
