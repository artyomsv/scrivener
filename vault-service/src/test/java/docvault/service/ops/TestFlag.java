package docvault.service.ops;

/**
 * Turns a feature flag on for a test of Quarkus. The service asks for a flag at each use, so it
 * needs no second start.
 */
public final class TestFlag implements AutoCloseable {

    private final String key;

    private TestFlag(Feature feature) {
        this.key = "docvault.features." + feature.name();
    }

    /** It is off again after {@link #close}. */
    public static TestFlag on(Feature feature) {
        TestFlag flag = new TestFlag(feature);
        System.setProperty(flag.key, "true");
        return flag;
    }

    @Override
    public void close() {
        System.clearProperty(key);
    }
}
