import com.sun.management.GarbageCollectionNotificationInfo;
import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import javax.management.NotificationEmitter;
import javax.management.openmbean.CompositeData;

/** Memory numbers of this process. */
final class Memory {
    private static final List<MemoryPoolMXBean> HEAP = ManagementFactory.getMemoryPoolMXBeans().stream()
            .filter(pool -> pool.getType() == MemoryType.HEAP).toList();
    private static final List<String> HEAP_NAMES = HEAP.stream().map(MemoryPoolMXBean::getName).toList();
    private static final AtomicLong HIGHEST_AFTER_GC = new AtomicLong();

    private Memory() {}

    /** Each collection of the JVM reports what is left. The highest value is close to the real need. */
    static void watch() {
        for (GarbageCollectorMXBean collector : ManagementFactory.getGarbageCollectorMXBeans()) {
            ((NotificationEmitter) collector).addNotificationListener((notice, unused) -> {
                if (notice.getType().equals(GarbageCollectionNotificationInfo.GARBAGE_COLLECTION_NOTIFICATION)) {
                    Map<String, MemoryUsage> after = GarbageCollectionNotificationInfo
                            .from((CompositeData) notice.getUserData()).getGcInfo().getMemoryUsageAfterGc();
                    long used = HEAP_NAMES.stream().mapToLong(name -> after.get(name).getUsed()).sum();
                    HIGHEST_AFTER_GC.accumulateAndGet(used, Math::max);
                }
            }, null, null);
        }
    }

    static long afterCollection() throws InterruptedException {
        for (int i = 0; i < 4; i++) {
            System.gc();
            Thread.sleep(150);
        }
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }

    static void resetPeak() {
        HEAP.forEach(MemoryPoolMXBean::resetPeakUsage);
        HIGHEST_AFTER_GC.set(0);
    }

    static long highestAfterGc() {
        return HIGHEST_AFTER_GC.get();
    }

    /** Highest use of the heap, garbage included. The sum of the pools, so it is an upper value. */
    static long peakWithGarbage() {
        return HEAP.stream().mapToLong(pool -> pool.getPeakUsage().getUsed()).sum();
    }

    static String process() throws IOException {
        return Files.readAllLines(Path.of("/proc/self/status")).stream()
                .filter(line -> line.startsWith("VmHWM") || line.startsWith("VmRSS"))
                .map(line -> line.replaceAll("[:\\s]+", "_")).collect(Collectors.joining(" "));
    }

    static String collectors() {
        return ManagementFactory.getGarbageCollectorMXBeans().stream()
                .map(one -> one.getName().replace(' ', '_')).collect(Collectors.joining(","));
    }
}
