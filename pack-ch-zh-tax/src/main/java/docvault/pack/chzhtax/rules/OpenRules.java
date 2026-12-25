package docvault.pack.chzhtax.rules;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What makes a line NOT_SUPPORTED (docs/spec/07, 4.2 and 10.2). A line is its section and code.
 *
 * @param byCount the line that an own entry opens if its number is more than 0
 * @param withSharedCustody lines that have a rule, but not for shared custody
 */
record OpenRules(
        List<OpenTopic> topics, Map<String, String> byCount, Set<String> withSharedCustody) {

    OpenRules {
        topics = List.copyOf(topics);
        byCount = Map.copyOf(byCount);
        withSharedCustody = Set.copyOf(withSharedCustody);
    }
}
