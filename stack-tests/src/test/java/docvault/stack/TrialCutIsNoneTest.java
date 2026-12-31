package docvault.stack;

import org.junit.jupiter.api.Tag;

@Tag("search")
class TrialCutIsNoneTest extends GzipHeaderTest {

    @Override
    String fault() {
        return "CUT_IS_NONE";
    }
}
