package docvault.service.pack;

import docvault.arch.Covers;
import docvault.pack.contract.PackContract;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/** T-PAC-01 for the packs for tests. So no other test works with a pack that has a fault. */
@Covers("FR-86")
class TestPacksContractTest {

    @TestFactory
    Stream<DynamicTest> theReadingPackKeepsTheContract() {
        return PackContract.testsFor(ReadingPack::new);
    }

    @TestFactory
    Stream<DynamicTest> theOtherPackKeepsTheContract() {
        return PackContract.testsFor(SmallPack::new);
    }
}
