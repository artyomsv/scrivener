package docvault.gateway;

import docvault.job.contract.JobLimits;
import java.util.Arrays;

/**
 * Counts the outputs of the one job of this unit (docs/spec/README, section 14: L37 and L43). A
 * repeat replaces the part with the same number, so it counts once, with its largest size.
 */
final class OutputBudget {

    private final long[] sizes = new long[JobLimits.MAX_OUTPUTS + 1];

    /** False if this output is one too many or too large. Then nothing is counted. */
    synchronized boolean take(int number, long size) {
        if (number < 1 || number > JobLimits.MAX_OUTPUTS) {
            return false;
        }
        long largest = Math.max(sizes[number], size);
        long others = Arrays.stream(sizes).sum() - sizes[number];
        if (others + largest > JobLimits.MAX_RESULT_BYTES) {
            return false;
        }
        sizes[number] = largest;
        return true;
    }
}
