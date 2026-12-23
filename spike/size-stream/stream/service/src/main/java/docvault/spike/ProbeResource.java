package docvault.spike;

import io.netty.util.internal.PlatformDependent;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.management.BufferPoolMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.stream.Collectors;

/** Only for the measurement. The proxy does not forward this path. */
@Path("/test")
public class ProbeResource {
    /** Heap after a collection, the highest use since the last call, and the memory of Netty outside the heap. */
    @GET
    @Path("/memory")
    public String memory() throws InterruptedException {
        List<MemoryPoolMXBean> heap = ManagementFactory.getMemoryPoolMXBeans().stream()
                .filter(pool -> pool.getType() == MemoryType.HEAP).toList();
        long peak = heap.stream().mapToLong(pool -> pool.getPeakUsage().getUsed()).sum();
        for (int i = 0; i < 3; i++) {
            System.gc();
            Thread.sleep(100);
        }
        long used = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
        heap.forEach(MemoryPoolMXBean::resetPeakUsage);
        long buffers = ManagementFactory.getPlatformMXBeans(BufferPoolMXBean.class).stream()
                .mapToLong(BufferPoolMXBean::getMemoryUsed).sum();
        String collectors = ManagementFactory.getGarbageCollectorMXBeans().stream()
                .map(one -> one.getName().replace(' ', '_')).collect(Collectors.joining(","));
        return "heap_after_gc_kib=" + used / 1024 + " heap_peak_with_garbage_kib=" + peak / 1024
                + " netty_direct_kib=" + PlatformDependent.usedDirectMemory() / 1024 + " java_buffers_kib="
                + buffers / 1024 + " max_heap_mib=" + Runtime.getRuntime().maxMemory() / (1 << 20)
                + " gc=" + collectors + "\n";
    }

    /** Plants a file with the marker for 3 s, to prove that the search sees a file of this process. */
    @GET
    @Path("/plant")
    public String plant(@QueryParam("marker") String marker) throws IOException, InterruptedException {
        java.nio.file.Path file = Files.createTempFile("planted-by-java", null);
        try (OutputStream out = Files.newOutputStream(file, StandardOpenOption.WRITE)) {
            Files.delete(file); // open, but without a name, like the temporary files of nginx
            out.write(marker.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            out.flush();
            Thread.sleep(3_000);
        }
        return "planted\n";
    }
}
