package docvault.service.ops;

import com.sun.management.HotSpotDiagnosticMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The real options of this process, not only the ones of our file (docs/spec/09, section 7.3). */
final class JavaOptions {

    /** Each of them adds options from outside. */
    private static final List<String> VARIABLES =
            List.of("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS");

    private static final List<String> HEAP_DUMPS =
            List.of("HeapDumpOnOutOfMemoryError", "HeapDumpBeforeFullGC", "HeapDumpAfterFullGC");

    private JavaOptions() {}

    /**
     * An option can be there twice. A switch for a heap dump comes from the machine itself, because
     * a file with options can set it too.
     */
    static List<String> ofThisProcess() {
        List<String> options =
                new ArrayList<>(ManagementFactory.getRuntimeMXBean().getInputArguments());
        options.addAll(inVariables(System.getenv()));
        HotSpotDiagnosticMXBean machine =
                ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class);
        for (String name : HEAP_DUMPS) {
            if (machine.getVMOption(name).getValue().equals("true")) {
                options.add("-XX:+" + name);
            }
        }
        return options;
    }

    /** Java also reads an option with quotes, for example -"javaagent:test.jar". */
    static List<String> inVariables(Map<String, String> environment) {
        List<String> options = new ArrayList<>();
        for (String name : VARIABLES) {
            String text = environment.getOrDefault(name, "").replaceAll("[\"']", "");
            options.addAll(List.of(text.strip().split("\\s+", -1)));
        }
        return options;
    }
}
