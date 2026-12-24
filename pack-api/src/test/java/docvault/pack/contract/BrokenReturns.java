package docvault.pack.contract;

import docvault.pack.api.CalculatedValue;
import docvault.pack.api.ConstantDef;
import docvault.pack.api.Guide;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.Pack;
import docvault.pack.api.YearFacts;
import docvault.pack.api.YearSupport;
import java.util.List;
import java.util.Optional;

/** Packs with one fault each in the constants or in the German texts of a return. */
final class BrokenReturns {

    private BrokenReturns() {}

    /** Its steps still name the constant. */
    private static class WithoutConstants extends TestPack {
        @Override
        public List<ConstantDef> constants(int year) {
            return List.of();
        }
    }

    static Pack withTwoEqualConstants() {
        return new TestPack() {
            @Override
            public List<ConstantDef> constants(int year) {
                ConstantDef constant = super.constants(year).getFirst();
                return List.of(constant, constant);
            }
        };
    }

    static Pack withAnUnknownConstantInTheGuide() {
        return new WithoutConstants() {
            @Override
            public List<CalculatedValue> calculatedValues(YearFacts facts) {
                return List.of();
            }
        };
    }

    static Pack withAnUnknownConstantInAValue() {
        return new WithoutConstants() {
            @Override
            public Guide guide(YearFacts facts, List<OwnEntry> entries) {
                return new Guide(id("form_name"), List.of());
            }
        };
    }

    /** Only the year without a return lists the constant. */
    static Pack withTheConstantInAnotherYear() {
        return new TestPack() {
            @Override
            public List<ConstantDef> constants(int year) {
                return yearSupport(year) == YearSupport.FULL ? List.of() : super.constants(year);
            }
        };
    }

    static Pack withAConstantWithoutSource() {
        return new TestPack() {
            @Override
            public List<ConstantDef> constants(int year) {
                return List.of(new ConstantDef(id("constant"), id("unknown"), "TEST-place"));
            }
        };
    }

    static Pack withoutText(String place) {
        return new TestPack() {
            @Override
            public Optional<String> germanText(String key) {
                return key.equals(id(place)) ? Optional.empty() : super.germanText(key);
            }
        };
    }

    static Pack withABlankText() {
        return new TestPack() {
            @Override
            public Optional<String> germanText(String key) {
                return Optional.of(" ");
            }
        };
    }

    static Pack withAMemoryInAConstant() {
        return new TestPack() {
            private int calls;

            @Override
            public List<ConstantDef> constants(int year) {
                calls++;
                return List.of(new ConstantDef(id("constant"), id("source"), "TEST-" + calls));
            }
        };
    }

    static Pack withAMemoryInAText() {
        return new TestPack() {
            private int calls;

            @Override
            public Optional<String> germanText(String key) {
                calls++;
                return Optional.of("TEST-" + calls);
            }
        };
    }

    private static String id(String name) {
        return TestPack.ID + "." + name;
    }
}
