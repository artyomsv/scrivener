package docvault.sandbox;

/** The limits of one container. The last two are the sizes of its memory folders. */
public record Resources(
        long memoryBytes, long nanoCpus, int maxProcesses, long workBytes, long tmpBytes) {}
