package docvault.service.job;

import io.netty.util.internal.PlatformDependent;
import java.lang.management.BufferPoolMXBean;
import java.lang.management.ManagementFactory;

/**
 * How much more memory this process holds than at the start: the heap after a clean-up, and the
 * memory outside of the heap that Netty takes for the network.
 */
public final class UsedMemory {

    private final long start = now();
    private long most;

    /** Slow, so a test calls it only a few times. */
    public void look() {
        most = Math.max(most, now() - start);
    }

    /** The largest growth that a look found. */
    public long most() {
        return most;
    }

    private static long now() {
        System.gc();
        long bytes = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
        for (BufferPoolMXBean pool : ManagementFactory.getPlatformMXBeans(BufferPoolMXBean.class)) {
            bytes += pool.getMemoryUsed();
        }
        // -1 when Netty does not count. Then its buffers are in the pools above.
        return bytes + Math.max(0, PlatformDependent.usedDirectMemory());
    }
}
