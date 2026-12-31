package docvault.stack;

import org.junit.jupiter.api.Tag;

@Tag("search")
class TrialOnlyKnownWritersTest extends GzipHeaderTest {

    @Override
    String fault() {
        return "ONLY_KNOWN_WRITERS";
    }
}
