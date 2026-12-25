package docvault.pack.contract;

import docvault.pack.api.Pack;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;

/**
 * T-PAC-01. A test class of a pack gives these tests back from a method with "TestFactory". That a
 * pack has no clock, file or network is the rule T-ARC-35, because a test cannot see it.
 */
public final class PackContract {

    /** One check of the contract. */
    private interface Check {
        void run(PackCase packCase);
    }

    private PackContract() {}

    /** The supplier makes a new pack each time, as each start of the service does. */
    public static Stream<DynamicTest> testsFor(Supplier<? extends Pack> packs) {
        return Stream.of(
                test(packs, "each ID starts with the pack ID", PackCase::idsStartWithThePackId),
                test(packs, "each text key starts with the pack ID", PackCase::keysAreOfThePack),
                test(packs, "all fields are known", PackCase::fieldsAreKnown),
                test(packs, "no type and no field is there twice", PackCase::definitionsAreUnique),
                test(packs, "an own entry has its own ID", PackCase::ownEntriesAreUnique),
                test(
                        packs,
                        "a year without a return has no own entry",
                        PackCase::onlyAReturnHasOwnEntries),
                test(packs, "no constant is there twice", PackCase::constantsAreUnique),
                test(packs, "a step names only constants of its year", PackCase::constantsAreKnown),
                test(packs, "each constant has a source of its year", PackCase::sourcesAreKnown),
                test(packs, "each label of a frozen copy has a German text", PackCase::labelsExist),
                test(
                        packs,
                        "the same input gives the same output",
                        PackCase::theSameInputGivesTheSameOutput));
    }

    /** Each text key that the pack gives for made-up facts in any year (T-PAC-08). */
    public static Set<String> textKeys(Pack pack) {
        return new PackCase(() -> pack).textKeys().collect(Collectors.toUnmodifiableSet());
    }

    private static DynamicTest test(Supplier<? extends Pack> packs, String name, Check check) {
        return DynamicTest.dynamicTest(name, () -> check.run(new PackCase(packs)));
    }
}
