package docvault.stack;

import org.junit.jupiter.api.Tag;

@Tag("search")
class TrialOldRuleTest extends GzipHeaderTest {

    @Override
    String fault() {
        return "OLD_RULE";
    }
}
